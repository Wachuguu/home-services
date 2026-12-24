package com.tasker.payment;

import com.tasker.catalogue.Catalogue.PricingType;

/** Who gets what, in whole shillings. The rule and its examples are in docs/FLOWS.md, section 10. */
public final class Money {

    /** The three always add up to what was paid. */
    public record Split(int refund, int commission, int provider) {}

    private Money() {}

    /** @param calloutFee on quote jobs we take no commission when only this fee is kept */
    public static Split split(PricingType type, int paid, int refund, int commissionPercent, int calloutFee) {
        if (refund < 0 || refund > paid) {
            throw new IllegalArgumentException("A refund of " + refund + " does not fit a payment of " + paid);
        }
        int kept = paid - refund;
        int percent = type == PricingType.QUOTE && kept <= calloutFee ? 0 : commissionPercent;
        int commission = Math.toIntExact((long) kept * percent / 100);
        return new Split(refund, commission, kept - commission);
    }

    /** The provider was already on the way. On quote jobs the call-out fee is what the visit costs. */
    public static int lateCancelFee(PricingType type, int paid, int highestKes, int highestPercent) {
        return type == PricingType.QUOTE ? paid : Math.min(highestKes, Math.toIntExact((long) paid * highestPercent / 100));
    }

    /** The whole late fee goes to the provider. */
    public static Split lateCancel(int paid, int fee) {
        return new Split(paid - fee, 0, fee);
    }
}
