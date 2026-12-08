package com.trading.model;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * An immutable record of an executed trade.
 *
 * <p>A trade is created by the matching engine when a buy order and a sell order
 * cross. It is never modified afterwards, so it can safely be stored, exported
 * and read by other threads.</p>
 *
 * <p>Fees are stored twice:</p>
 * <ul>
 *   <li>{@code commission}, {@code stampTax} and {@code transferFee} keep the
 *       aggregate amounts used by older code (commission and transfer fee cover
 *       both sides, stamp tax is paid by the seller only);</li>
 *   <li>{@code buyerCommission}, {@code sellerCommission},
 *       {@code buyerTransferFee}, {@code sellerTransferFee} and
 *       {@code sellerStampTax} give the exact per-side breakdown used by the
 *       CSV export and by fee reporting.</li>
 * </ul>
 *
 * <p>For a symmetric fee schedule the aggregate fields equal the sum of the
 * corresponding per-side fields. The old aggregate constructor splits the
 * totals evenly, which preserves backward compatibility for callers that only
 * know the totals.</p>
 */
public final class Trade {

    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("HH:mm:ss.SSS");

    private final long id;
    private final long sequence;
    private final String symbol;
    private final double price;
    private final int quantity;
    private final String buyerId;
    private final String sellerId;
    private final long buyOrderId;
    private final long sellOrderId;

    /** Aggregate commission of both sides, kept for compatibility. */
    private final double commission;

    /** Aggregate stamp tax (seller only), kept for compatibility. */
    private final double stampTax;

    /** Aggregate transfer fee of both sides, kept for compatibility. */
    private final double transferFee;

    private final double buyerCommission;
    private final double sellerCommission;
    private final double buyerTransferFee;
    private final double sellerTransferFee;
    private final double sellerStampTax;

    private final LocalDateTime timestamp;

    /**
     * Creates a trade without fees. Kept for tests and for a frictionless market.
     */
    public Trade(long id, long sequence, String symbol, double price, int quantity,
                 String buyerId, String sellerId, long buyOrderId, long sellOrderId,
                 LocalDateTime timestamp) {
        this(id, sequence, symbol, price, quantity, buyerId, sellerId,
                buyOrderId, sellOrderId, 0.0, 0.0, 0.0, timestamp);
    }

    /**
     * Backward-compatible constructor with aggregate fees only.
     *
     * <p>The per-side fields are derived by splitting commission and transfer
     * fee evenly, and by assigning the whole stamp tax to the seller. New code
     * should use the constructor that receives the per-side amounts.</p>
     */
    public Trade(long id, long sequence, String symbol, double price, int quantity,
                 String buyerId, String sellerId, long buyOrderId, long sellOrderId,
                 double commission, double stampTax, double transferFee,
                 LocalDateTime timestamp) {
        this(id, sequence, symbol, price, quantity, buyerId, sellerId,
                buyOrderId, sellOrderId, commission, stampTax, transferFee,
                commission / 2.0, commission / 2.0,
                transferFee / 2.0, transferFee / 2.0,
                stampTax, timestamp);
    }

    /**
     * Full constructor used by the matching engine.
     *
     * @param commission        aggregate commission of both sides
     * @param stampTax          aggregate stamp tax (seller)
     * @param transferFee       aggregate transfer fee of both sides
     * @param buyerCommission   commission paid by the buyer
     * @param sellerCommission  commission paid by the seller
     * @param buyerTransferFee  transfer fee paid by the buyer
     * @param sellerTransferFee transfer fee paid by the seller
     * @param sellerStampTax    stamp tax paid by the seller
     */
    public Trade(long id, long sequence, String symbol, double price, int quantity,
                 String buyerId, String sellerId, long buyOrderId, long sellOrderId,
                 double commission, double stampTax, double transferFee,
                 double buyerCommission, double sellerCommission,
                 double buyerTransferFee, double sellerTransferFee,
                 double sellerStampTax, LocalDateTime timestamp) {
        this.id = id;
        this.sequence = sequence;
        this.symbol = symbol;
        this.price = price;
        this.quantity = quantity;
        this.buyerId = buyerId;
        this.sellerId = sellerId;
        this.buyOrderId = buyOrderId;
        this.sellOrderId = sellOrderId;
        this.commission = commission;
        this.stampTax = stampTax;
        this.transferFee = transferFee;
        this.buyerCommission = buyerCommission;
        this.sellerCommission = sellerCommission;
        this.buyerTransferFee = buyerTransferFee;
        this.sellerTransferFee = sellerTransferFee;
        this.sellerStampTax = sellerStampTax;
        this.timestamp = timestamp;
    }

    public long getId() {
        return id;
    }

    public long getSequence() {
        return sequence;
    }

    public String getSymbol() {
        return symbol;
    }

    public double getPrice() {
        return price;
    }

    public int getQuantity() {
        return quantity;
    }

    public String getBuyerId() {
        return buyerId;
    }

    public String getSellerId() {
        return sellerId;
    }

    public long getBuyOrderId() {
        return buyOrderId;
    }

    public long getSellOrderId() {
        return sellOrderId;
    }

    /**
     * @return total commission of both sides (compatibility field)
     */
    public double getCommission() {
        return commission;
    }

    /**
     * @return stamp tax, paid by the seller (compatibility field)
     */
    public double getStampTax() {
        return stampTax;
    }

    /**
     * @return total transfer fee of both sides (compatibility field)
     */
    public double getTransferFee() {
        return transferFee;
    }

    public double getBuyerCommission() {
        return buyerCommission;
    }

    public double getSellerCommission() {
        return sellerCommission;
    }

    public double getBuyerTransferFee() {
        return buyerTransferFee;
    }

    public double getSellerTransferFee() {
        return sellerTransferFee;
    }

    /**
     * @return stamp tax paid by the seller; the buyer never pays stamp tax
     */
    public double getSellerStampTax() {
        return sellerStampTax;
    }

    /**
     * @return all fees of the buyer: commission + transfer fee
     */
    public double getBuyerFees() {
        return buyerCommission + buyerTransferFee;
    }

    /**
     * @return all fees of the seller: commission + transfer fee + stamp tax
     */
    public double getSellerFees() {
        return sellerCommission + sellerTransferFee + sellerStampTax;
    }

    /**
     * @return all fees of this execution (aggregate fields)
     */
    public double getTotalFees() {
        return commission + stampTax + transferFee;
    }

    public LocalDateTime getTimestamp() {
        return timestamp;
    }

    /**
     * @return traded value, i.e. {@code price * quantity}
     */
    public double getNotional() {
        return price * quantity;
    }

    @Override
    public String toString() {
        String base = String.format(Locale.US,
                "%s | %s | %d shares @ %.2f | buyer=%s seller=%s",
                timestamp.format(TIME_FORMAT), symbol, quantity, price, buyerId, sellerId);
        if (getTotalFees() > 0) {
            return base + String.format(Locale.US,
                    " | fees %.2f (commission %.2f, stamp %.2f, transfer %.2f)",
                    getTotalFees(), commission, stampTax, transferFee);
        }
        return base;
    }
}
