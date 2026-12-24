package com.medicore.hms.pharmacy;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Set;

/**
 * GST on medicines sold at MRP. In India the printed MRP already includes GST, so the tax is worked
 * backwards from the price: tax = price x rate / (100 + rate), split equally into CGST and SGST
 * (sale within Maharashtra). CGST and SGST are rounded to the paisa and the taxable value is what is
 * left, so taxable value + CGST + SGST always equals the price exactly.
 */
public final class Gst {

    public static final Set<BigDecimal> RATES = Set.of(new BigDecimal("0.00"), new BigDecimal("5.00"),
            new BigDecimal("12.00"), new BigDecimal("18.00"));

    public record Split(BigDecimal taxableValue, BigDecimal cgst, BigDecimal sgst) {
        public BigDecimal tax() {
            return cgst.add(sgst);
        }
    }

    private Gst() {
    }

    public static boolean allowedRate(BigDecimal rate) {
        return rate != null && RATES.contains(rate.setScale(2, RoundingMode.HALF_UP));
    }

    /** Splits a GST-inclusive amount (rupees, two decimals) at the given rate (0, 5, 12 or 18). */
    public static Split fromInclusive(BigDecimal inclusiveAmount, BigDecimal ratePercent) {
        BigDecimal amount = inclusiveAmount.setScale(2, RoundingMode.HALF_UP);
        if (amount.signum() < 0) {
            throw new IllegalArgumentException("Amount cannot be negative");
        }
        if (!allowedRate(ratePercent)) {
            throw new IllegalArgumentException("GST rate must be 0, 5, 12 or 18");
        }
        BigDecimal rate = ratePercent.setScale(2, RoundingMode.HALF_UP);
        if (rate.signum() == 0) {
            return new Split(amount, BigDecimal.ZERO.setScale(2), BigDecimal.ZERO.setScale(2));
        }
        BigDecimal half = amount.multiply(rate)
                .divide(BigDecimal.valueOf(100).add(rate).multiply(BigDecimal.valueOf(2)), 2, RoundingMode.HALF_UP);
        BigDecimal taxable = amount.subtract(half.multiply(BigDecimal.valueOf(2)));
        return new Split(taxable, half, half);
    }
}
