package com.smartverse.churchlitebackend.service.socialstock;

import com.smartverse.churchlitebackend.authorization.exception.ServiceException;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;

final class StockRules {
    private static final BigDecimal MAX_QUANTITY = new BigDecimal("999999999999.999");
    private static final ZoneId STOCK_ZONE = ZoneId.of("America/Sao_Paulo");

    static BigDecimal decimal(Double value) {
        return BigDecimal.valueOf(value);
    }

    static BigDecimal quantity(Double value) {
        if (value == null || !Double.isFinite(value)) throw invalid("social_stock_quantity_invalid");
        var number = decimal(value).stripTrailingZeros();
        if (number.scale() > 3 || number.abs().compareTo(MAX_QUANTITY) > 0) {
            throw invalid("social_stock_quantity_invalid");
        }
        return number;
    }

    static Double positiveBalance(BigDecimal balance) {
        if (balance.signum() < 0) throw invalid("social_stock_insufficient_balance");
        if (balance.compareTo(MAX_QUANTITY) > 0) throw invalid("social_stock_quantity_invalid");
        return balance.doubleValue();
    }

    static LocalDate today() {
        return LocalDate.now(STOCK_ZONE);
    }

    static ServiceException invalid(String key) {
        return new ServiceException(HttpStatus.BAD_REQUEST, key);
    }

    private StockRules() {
    }
}
