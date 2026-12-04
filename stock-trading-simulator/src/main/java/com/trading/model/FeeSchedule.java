package com.trading.model;

/**
 * Transaction-cost rules: commission, stamp tax and transfer fee.
 *
 * <p>A-share conventions implemented here:</p>
 * <ul>
 *   <li><strong>commission</strong> is charged on both sides;</li>
 *   <li><strong>stamp tax</strong> is charged to the seller only;</li>
 *   <li><strong>transfer fee</strong> is charged on both sides.</li>
 * </ul>
 *
 * <p>Fees are proportional to the traded notional and intentionally kept
 * unrounded here. The engine deducts the exact amount from cash, while the CSV
 * and the console display them rounded to two decimals. Keeping them
 * unrounded makes the buyer's frozen-cash reservation exactly additive over
 * partial fills; a per-fill cent rounding could otherwise leave the frozen
 * balance a few cents short.</p>
 */
public final class FeeSchedule {

    /** No fees; useful for unit tests and for an "ideal" market. */
    public static final FeeSchedule ZERO = new FeeSchedule(0.0, 0.0, 0.0);

    private final double commissionRate;
    private final double stampTaxRate;
    private final double transferFeeRate;

    /**
     * @param commissionRate commission charged to each side, e.g. {@code 0.0003}
     * @param stampTaxRate   stamp tax charged to the seller, e.g. {@code 0.0005}
     * @param transferFeeRate transfer fee charged to each side, e.g. {@code 0.00001}
     */
    public FeeSchedule(double commissionRate, double stampTaxRate, double transferFeeRate) {
        this.commissionRate = requireRate(commissionRate, "commission rate");
        this.stampTaxRate = requireRate(stampTaxRate, "stamp tax rate");
        this.transferFeeRate = requireRate(transferFeeRate, "transfer fee rate");
    }

    public double getCommissionRate() {
        return commissionRate;
    }

    public double getStampTaxRate() {
        return stampTaxRate;
    }

    public double getTransferFeeRate() {
        return transferFeeRate;
    }

    public boolean isZero() {
        return commissionRate == 0.0 && stampTaxRate == 0.0 && transferFeeRate == 0.0;
    }

    /**
     * @return commission charged to one side for the given notional
     */
    public double commission(double notional) {
        return notional * commissionRate;
    }

    /**
     * @return stamp tax; only a seller pays it
     */
    public double stampTax(double notional, Side side) {
        return side == Side.SELL ? notional * stampTaxRate : 0.0;
    }

    /**
     * @return transfer fee charged to one side
     */
    public double transferFee(double notional) {
        return notional * transferFeeRate;
    }

    /**
     * @return total fees paid by the buyer: commission + transfer fee
     */
    public double buyerFee(double notional) {
        return notional * (commissionRate + transferFeeRate);
    }

    /**
     * @return total fees paid by the seller: commission + stamp tax + transfer fee
     */
    public double sellerFee(double notional) {
        return notional * (commissionRate + stampTaxRate + transferFeeRate);
    }

    /**
     * Multiplier used to reserve cash for a buy order: the buyer must freeze
     * the notional plus its two fees.
     */
    public double buyerReservationFactor() {
        return 1.0 + commissionRate + transferFeeRate;
    }

    /**
     * @return total fees paid by both sides for one execution
     */
    public double totalFee(double notional) {
        return buyerFee(notional) + sellerFee(notional);
    }

    private static double requireRate(double rate, String what) {
        if (!(rate >= 0) || !Double.isFinite(rate) || rate >= 1.0) {
            throw new IllegalArgumentException(what + " must be in [0, 1): " + rate);
        }
        return rate;
    }

    @Override
    public String toString() {
        return "FeeSchedule[commission=" + commissionRate
                + ", stampTax=" + stampTaxRate
                + ", transfer=" + transferFeeRate + ']';
    }
}
