package com.medicore.hms.billing;

/** How a payment was received. In the MVP every payment is recorded by the cashier; there is no live gateway. */
public enum PaymentMode {
    CASH,
    UPI,
    CARD
}
