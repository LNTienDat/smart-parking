package vn.edu.parking.service;

import vn.edu.parking.model.FeeBreakdown;
import vn.edu.parking.model.ParkingSession;

/** Không ghi giao dịch khi số tiền mới khác số tiền nhân viên đang xác nhận. */
public class FeeChangedException extends IllegalStateException {
    private final ParkingSession session;
    private final FeeBreakdown breakdown;

    public FeeChangedException(ParkingSession session, FeeBreakdown breakdown) {
        super("Phí đã thay đổi. Vui lòng kiểm tra số tiền mới và xác nhận lại.");
        this.session = session;
        this.breakdown = breakdown;
    }

    public ParkingSession getSession() { return session; }
    public FeeBreakdown getBreakdown() { return breakdown; }
}
