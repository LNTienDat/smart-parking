package vn.edu.parking.util;

/** Không cho phép tiền bị tràn số thành giá trị âm hoặc một khoản tiền nhỏ hơn. */
public final class Amounts {
    private Amounts() { }

    public static long multiply(long amount, long count) {
        try { return Math.multiplyExact(amount, count); }
        catch (ArithmeticException ex) { throw new IllegalArgumentException("Số tiền hoặc thời gian gửi vượt giới hạn cho phép.", ex); }
    }

    public static long add(long first, long second) {
        try { return Math.addExact(first, second); }
        catch (ArithmeticException ex) { throw new IllegalArgumentException("Tổng số tiền vượt giới hạn cho phép.", ex); }
    }
}
