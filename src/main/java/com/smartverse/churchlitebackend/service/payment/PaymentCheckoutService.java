package com.smartverse.churchlitebackend.service.payment;

import com.smartverse.churchlitebackend.authorization.exception.ServiceException;
import com.smartverse.churchlitebackend.authorization.tenant.TenantContext;
import com.smartverse.churchlitebackend.client.payment.SmartPaymentClient;
import com.smartverse.churchlitebackend.config.database.TenantSchemaInterceptor;
import com.smartverse.churchlitebackend.config.migration.DBMigration;
import com.smartverse.churchlitebackend.repository.payment.BillingDiscountCustomRepository;
import com.smartverse.churchlitebackend.repository.payment.SubscriptionPaymentCustomRepository;
import com.smartverse.churchlitebackend.repository.payment.PromotionCodeCustomRepository;
import com.smartverse.churchlitebackend.repository.payment.PromotionRedemptionCustomRepository;
import com.smartverse.churchlitebackend.dtos.PaymentHistoryItemDTO;
import com.smartverse.churchlitebackend.endpoints.CreatePaymentLinkOutput;
import com.smartverse.churchlitebackend.endpoints.GetPaymentHistoryOutput;
import com.smartverse.churchlitebackend.endpoints.QuoteSubscriptionPaymentOutput;
import com.smartverse.churchlitebackend.entities.BillingDiscountEntity;
import com.smartverse.churchlitebackend.entities.PromotionCodeEntity;
import com.smartverse.churchlitebackend.entities.PromotionRedemptionEntity;
import com.smartverse.churchlitebackend.entities.SubscriptionPlanEntity;
import com.smartverse.churchlitebackend.service.subscription.SubscriptionCache;
import com.smartverse.churchlitebackend.entities.SubscriptionPaymentEntity;
import com.smartverse.churchlitebackend.enums.BillingCycle;
import com.smartverse.churchlitebackend.enums.PaymentStatus;
import com.smartverse.churchlitebackend.repositories.SubscriptionPlanRepository;
import feign.FeignException;
import jakarta.persistence.EntityManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Locale;
import java.util.function.Supplier;

@Service
public class PaymentCheckoutService {
    private static final Logger LOGGER = LoggerFactory.getLogger(PaymentCheckoutService.class);
    private static final String ADMIN_TENANT = "admin";
    private static final String SERVICE = "CHURCH_LITE";
    private static final ZoneId PROMOTION_TIME_ZONE = ZoneId.of("America/Sao_Paulo");

    private final PromotionCodeCustomRepository promotionRepository;
    private final PromotionRedemptionCustomRepository redemptionRepository;
    private final PaymentConfirmationService paymentConfirmation;
    private final SubscriptionCache subscriptionCache;

    private final SmartPaymentClient smartPaymentClient;
    private final BillingDiscountCustomRepository discountRepository;
    private final SubscriptionPaymentCustomRepository paymentRepository;
    private final SubscriptionPlanRepository planRepository;
    private final DBMigration dbMigration;
    private final TenantSchemaInterceptor tenantSchemaInterceptor;
    private final EntityManager entityManager;
    private final TransactionTemplate transactionTemplate;

    public PaymentCheckoutService(
            SmartPaymentClient smartPaymentClient,
            PromotionCodeCustomRepository promotionRepository,
            PromotionRedemptionCustomRepository redemptionRepository,
            PaymentConfirmationService paymentConfirmation,
            SubscriptionCache subscriptionCache,
            BillingDiscountCustomRepository discountRepository,
            SubscriptionPaymentCustomRepository paymentRepository,
            SubscriptionPlanRepository planRepository,
            DBMigration dbMigration,
            TenantSchemaInterceptor tenantSchemaInterceptor,
            EntityManager entityManager,
            TransactionTemplate transactionTemplate) {
        this.smartPaymentClient = smartPaymentClient;
        this.promotionRepository = promotionRepository;
        this.redemptionRepository = redemptionRepository;
        this.paymentConfirmation = paymentConfirmation;
        this.subscriptionCache = subscriptionCache;
        this.discountRepository = discountRepository;
        this.paymentRepository = paymentRepository;
        this.planRepository = planRepository;
        this.dbMigration = dbMigration;
        this.tenantSchemaInterceptor = tenantSchemaInterceptor;
        this.entityManager = entityManager;
        this.transactionTemplate = transactionTemplate;
    }

    public QuoteSubscriptionPaymentOutput quote(String planCode, BillingCycle billingCycle, String promotionCode) {
        String tenant = requireTenant();
        return inAdminTransaction(() -> checkoutDetails(tenant, planCode, billingCycle, promotionCode, false)
                .price().toOutput());
    }

    public CreatePaymentLinkOutput createLink(
            String planCode,
            BillingCycle billingCycle,
            String promotionCode,
            Integer expectedAmountCents,
            String authorization) {
        String tenant = requireTenant();
        if (authorization == null || authorization.isBlank()) {
            throw new ServiceException(HttpStatus.UNAUTHORIZED, "payment_authorization_required");
        }

        SubscriptionPaymentEntity payment = inAdminTransaction(
                () -> preparePayment(tenant, planCode, billingCycle, promotionCode, expectedAmountCents));
        var output = new CreatePaymentLinkOutput();
        if (payment.getAmountCents() == 0) {
            subscriptionCache.evict(tenant);
            output.status = PaymentStatus.PAID.name();
            output.activated = true;
            output.reused = false;
            return output;
        }

        var request = new SmartPaymentClient.PaymentLinkRequest(SERVICE, payment.getAmountCents(), payment.getId());
        SmartPaymentClient.PaymentLinkResponse provider;
        try {
            provider = smartPaymentClient.createPaymentLink(authorization, request);
        } catch (FeignException exception) {
            LOGGER.warn("Smart Payment request failed: paymentId={}, status={}", payment.getId(), exception.status());
            throw new ServiceException(HttpStatus.BAD_GATEWAY, "payment_service_unavailable");
        }
        validateProviderResponse(provider);

        inAdminTransaction(() -> {
            paymentRepository.lockTenant(tenant);
            var stored = paymentRepository.findById(payment.getId())
                    .orElseThrow(() -> new ServiceException(HttpStatus.NOT_FOUND, "payment_charge_not_found"));
            if (stored.getStatus() == PaymentStatus.PENDING && stored.getOrderNsu() == null) {
                stored.setOrderNsu(provider.orderNsu());
                stored.setUpdatedAt(LocalDateTime.now());
                paymentRepository.save(stored);
            }
            return null;
        });

        output.url = provider.url();
        output.orderNsu = provider.orderNsu();
        output.status = provider.status();
        output.reused = provider.reused();
        output.activated = false;
        return output;
    }

    public GetPaymentHistoryOutput history() {
        String tenant = requireTenant();
        return inAdminTransaction(() -> {
            var output = new GetPaymentHistoryOutput();
            output.payments = paymentRepository.findAllByTenantOrderByCreatedAtDesc(tenant)
                    .stream()
                    .map(this::toHistoryItem)
                    .toList();
            return output;
        });
    }

    private SubscriptionPaymentEntity preparePayment(
            String tenant, String planCode, BillingCycle billingCycle, String promotionCode, Integer expectedAmountCents) {
        paymentRepository.lockTenant(tenant);
        var details = checkoutDetails(tenant, planCode, billingCycle, promotionCode, true);
        var price = details.price();
        if (expectedAmountCents != null && expectedAmountCents != price.amountCents()) {
            throw new ServiceException(HttpStatus.CONFLICT, "payment_quote_changed");
        }
        if (details.pendingPayment() != null) {
            return details.pendingPayment();
        }
        if (details.promotion() == null) {
            var existing = paymentRepository.findPendingWithoutPromotion(
                    tenant, details.plan().getCode(), billingCycle, PaymentStatus.PENDING, price.amountCents());
            if (existing.isPresent()) {
                return existing.get();
            }
        }

        var now = LocalDateTime.now();
        var payment = new SubscriptionPaymentEntity();
        payment.setTenant(tenant);
        payment.setPlanCode(details.plan().getCode());
        payment.setBillingCycle(billingCycle);
        payment.setMonths(details.cycle().getMonths());
        payment.setBaseAmountCents(price.baseAmountCents());
        payment.setDiscountPercentage(details.cycle().getDiscountPercentage());
        payment.setAmountCents(price.amountCents());
        payment.setStatus(PaymentStatus.PENDING);
        payment.setCreatedAt(now);
        payment.setUpdatedAt(now);
        paymentRepository.saveAndFlush(payment);

        if (details.promotion() != null) {
            var redemption = new PromotionRedemptionEntity();
            redemption.setPromotionCodeId(details.promotion().getId());
            redemption.setTenant(tenant.toLowerCase(Locale.ROOT));
            redemption.setPaymentId(payment.getId());
            redemption.setDiscountPercentage(price.promotionDiscountPercentage());
            redemptionRepository.save(redemption);
        }
        if (payment.getAmountCents() == 0) {
            paymentConfirmation.settle(payment, now, null);
        }
        return payment;
    }

    private CheckoutDetails checkoutDetails(
            String tenant, String planCode, BillingCycle billingCycle, String promotionCode, boolean reserve) {
        if (planCode == null || planCode.isBlank()
                || billingCycle == null
                || "FREE".equalsIgnoreCase(planCode)) {
            throw new ServiceException(HttpStatus.BAD_REQUEST, "payment_paid_plan_required");
        }
        var plan = planRepository.findAll().stream()
                .filter(item -> planCode.equalsIgnoreCase(item.getCode()) && item.isActive())
                .findFirst()
                .orElseThrow(() -> new ServiceException(HttpStatus.NOT_FOUND, "subscription_plan_not_found"));
        if (plan.getPriceMonthly() == null || plan.getPriceMonthly() <= 0) {
            throw new ServiceException(HttpStatus.BAD_REQUEST, "payment_plan_unavailable");
        }
        var cycle = discountRepository.findByBillingCycleAndActiveTrue(billingCycle)
                .orElseThrow(() -> new ServiceException(HttpStatus.BAD_REQUEST, "payment_billing_cycle_unavailable"));

        if (promotionCode == null || promotionCode.isBlank()) {
            return new CheckoutDetails(plan, cycle, null, null, priceFor(plan, cycle, 0));
        }

        var code = promotionCode.strip().toUpperCase(Locale.ROOT);
        if (code.length() > 80) {
            throw new ServiceException(HttpStatus.BAD_REQUEST, "promotion_code_invalid");
        }
        var promotion = (reserve ? promotionRepository.lockByCode(code) : promotionRepository.findByCode(code))
                .orElseThrow(() -> new ServiceException(HttpStatus.BAD_REQUEST, "promotion_code_invalid"));
        var redemption = redemptionRepository.findByPromotionCodeIdAndTenant(
                promotion.getId(), tenant.toLowerCase(Locale.ROOT));
        if (redemption.isPresent()) {
            var previous = paymentRepository.findById(redemption.get().getPaymentId()).orElseThrow();
            if (previous.getStatus() == PaymentStatus.PAID) {
                throw new ServiceException(HttpStatus.CONFLICT, "promotion_code_already_used");
            }
            if (previous.getStatus() == PaymentStatus.PENDING && billingCycle == previous.getBillingCycle()
                    && plan.getCode().equals(previous.getPlanCode())) {
                var price = Price.fromAmounts(previous.getBaseAmountCents(), previous.getMonths(),
                        previous.getDiscountPercentage(), redemption.get().getDiscountPercentage(),
                        previous.getAmountCents());
                return new CheckoutDetails(plan, cycle, promotion, previous, price);
            }
            throw new ServiceException(HttpStatus.CONFLICT, "promotion_code_pending");
        }

        if (!plan.getId().equals(promotion.getPlanId()) || promotion.getBillingCycle() != billingCycle) {
            throw new ServiceException(HttpStatus.BAD_REQUEST, "promotion_code_offer_mismatch");
        }
        if (promotion.getValidUntil() != null && promotion.getValidUntil().isBefore(LocalDate.now(PROMOTION_TIME_ZONE))) {
            throw new ServiceException(HttpStatus.BAD_REQUEST, "promotion_code_expired");
        }
        if (promotion.getTenantLimit() > 0
                && redemptionRepository.countByPromotionCodeId(promotion.getId()) >= promotion.getTenantLimit()) {
            throw new ServiceException(HttpStatus.CONFLICT, "promotion_code_limit_reached");
        }
        return new CheckoutDetails(plan, cycle, promotion, null, priceFor(plan, cycle, promotion.getDiscountPercentage()));
    }

    private Price priceFor(SubscriptionPlanEntity plan, BillingDiscountEntity cycle, int promotionPercent) {
        int monthlyCents = BigDecimal.valueOf(plan.getPriceMonthly()).movePointRight(2)
                .setScale(0, RoundingMode.HALF_UP).intValueExact();
        int base = Math.multiplyExact(monthlyCents, cycle.getMonths());
        int subtotal = Price.afterDiscount(base, cycle.getDiscountPercentage());
        if (subtotal <= 0) {
            throw new ServiceException(HttpStatus.BAD_REQUEST, "payment_plan_unavailable");
        }
        int amount = promotionPercent == 100 ? 0 : Math.max(1, Price.afterDiscount(subtotal, promotionPercent));
        return Price.fromAmounts(base, cycle.getMonths(), cycle.getDiscountPercentage(), promotionPercent, amount);
    }

    private record CheckoutDetails(SubscriptionPlanEntity plan, BillingDiscountEntity cycle,
                                   PromotionCodeEntity promotion, SubscriptionPaymentEntity pendingPayment, Price price) { }

    private record Price(int baseAmountCents, int monthlyAmountCents, int cycleDiscountCents,
                         int promotionDiscountCents, int promotionDiscountPercentage, int amountCents) {

        private static Price fromAmounts(int base, int months, double cyclePercent, int promotionPercent, int amount) {
            int subtotal = afterDiscount(base, cyclePercent);
            return new Price(base, base / months, base - subtotal, subtotal - amount, promotionPercent, amount);
        }

        private static int afterDiscount(int base, double percentage) {
            return BigDecimal.valueOf(base).multiply(BigDecimal.ONE.subtract(BigDecimal.valueOf(percentage).movePointLeft(2)))
                    .setScale(0, RoundingMode.HALF_UP).intValueExact();
        }

        private QuoteSubscriptionPaymentOutput toOutput() {
            var output = new QuoteSubscriptionPaymentOutput();
            output.baseAmountCents = baseAmountCents;
            output.monthlyAmountCents = monthlyAmountCents;
            output.cycleDiscountCents = cycleDiscountCents;
            output.promotionDiscountCents = promotionDiscountCents;
            output.promotionDiscountPercentage = promotionDiscountPercentage;
            output.amountCents = amountCents;
            return output;
        }
    }

    private PaymentHistoryItemDTO toHistoryItem(SubscriptionPaymentEntity payment) {
        var output = new PaymentHistoryItemDTO();
        output.id = payment.getId();
        output.planCode = payment.getPlanCode();
        output.billingCycle = payment.getBillingCycle();
        output.amountCents = payment.getAmountCents();
        output.status = payment.getStatus();
        output.createdAt = payment.getCreatedAt();
        output.paidAt = payment.getPaidAt();
        output.coverageStartAt = payment.getCoverageStartAt();
        output.coverageEndAt = payment.getCoverageEndAt();
        return output;
    }

    private void validateProviderResponse(SmartPaymentClient.PaymentLinkResponse response) {
        if (response == null || response.url() == null || response.url().isBlank()
                || response.orderNsu() == null || response.orderNsu().isBlank()
                || response.status() == null || response.status().isBlank()) {
            throw new ServiceException(HttpStatus.BAD_GATEWAY, "payment_service_invalid_response");
        }
    }

    private String requireTenant() {
        String tenant = TenantContext.getCurrentTenant();
        if (tenant == null || tenant.isBlank() || ADMIN_TENANT.equalsIgnoreCase(tenant)) {
            throw new ServiceException(HttpStatus.FORBIDDEN, "subscription_tenant_not_identified");
        }
        return tenant;
    }

    private <T> T inAdminTransaction(Supplier<T> operation) {
        String previousTenant = TenantContext.getCurrentTenant();
        try {
            selectTenant(ADMIN_TENANT);
            return transactionTemplate.execute(status -> operation.get());
        } finally {
            entityManager.clear();
            TenantContext.setCurrentTenant(previousTenant);
            if (previousTenant != null && !previousTenant.isBlank()) {
                dbMigration.loadMigrateTenants(previousTenant);
                tenantSchemaInterceptor.switchSchema();
            }
        }
    }

    private void selectTenant(String tenant) {
        dbMigration.loadMigrateTenants(tenant);
        TenantContext.setCurrentTenant(tenant);
        tenantSchemaInterceptor.switchSchema();
    }
}
