package com.smartverse.churchlitebackend.controller.payment;

import com.smartverse.churchlitebackend.service.payment.PaymentCheckoutService;
import com.smartverse.churchlitebackend.endpoints.CreatePaymentLink;
import com.smartverse.churchlitebackend.endpoints.CreatePaymentLinkInput;
import com.smartverse.churchlitebackend.endpoints.CreatePaymentLinkOutput;
import com.smartverse.churchlitebackend.endpoints.GetPaymentHistory;
import com.smartverse.churchlitebackend.endpoints.GetPaymentHistoryOutput;
import com.smartverse.churchlitebackend.endpoints.QuoteSubscriptionPayment;
import com.smartverse.churchlitebackend.endpoints.QuoteSubscriptionPaymentInput;
import com.smartverse.churchlitebackend.endpoints.QuoteSubscriptionPaymentOutput;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class PaymentController implements CreatePaymentLink, GetPaymentHistory, QuoteSubscriptionPayment {
    private final PaymentCheckoutService checkoutService;
    private final HttpServletRequest request;

    public PaymentController(
            PaymentCheckoutService checkoutService,
            HttpServletRequest request) {
        this.checkoutService = checkoutService;
        this.request = request;
    }

    @Override
    public ResponseEntity<CreatePaymentLinkOutput> createPaymentLink(CreatePaymentLinkInput input) {
        return ResponseEntity.ok(checkoutService.createLink(
                input.planCode,
                input.billingCycle,
                input.promotionCode,
                input.expectedAmountCents,
                request.getHeader("Authorization")));
    }

    @Override
    public ResponseEntity<QuoteSubscriptionPaymentOutput> quoteSubscriptionPayment(QuoteSubscriptionPaymentInput input) {
        return ResponseEntity.ok(checkoutService.quote(input.planCode, input.billingCycle, input.promotionCode));
    }

    @Override
    public ResponseEntity<GetPaymentHistoryOutput> getPaymentHistory() {
        return ResponseEntity.ok(checkoutService.history());
    }
}
