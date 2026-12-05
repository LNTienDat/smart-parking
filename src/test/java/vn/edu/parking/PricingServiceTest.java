package vn.edu.parking;

import org.junit.jupiter.api.Test;
import vn.edu.parking.model.FeeBreakdown;
import vn.edu.parking.model.PricingRule;
import vn.edu.parking.model.VehicleType;
import vn.edu.parking.service.PricingService;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

class PricingServiceTest {
    private final PricingService service = new PricingService();

    @Test
    void chargesNextHourAsSoonAsBoundaryIsExceeded() {
        PricingRule rule = new PricingRule(VehicleType.MOTORBIKE, 5_000, 0, 10_000, 50_000, 120_000);
        LocalDateTime in = LocalDateTime.of(2026, 11, 17, 8, 0);
        assertEquals(5_000, service.calculate(in, in.plusHours(1), rule, false).finalFee());
        assertEquals(10_000, service.calculate(in, in.plusHours(1).plusNanos(1), rule, false).finalFee());
        assertEquals(10_000, service.calculate(in, in.plusHours(1).plusSeconds(59), rule, false).finalFee());
    }

    @Test
    void freePeriodEndsImmediatelyAfterItsExactBoundary() {
        PricingRule rule = new PricingRule(VehicleType.MOTORBIKE, 3_000, 15, 5_000, 35_000, 80_000);
        LocalDateTime in = LocalDateTime.of(2026, 11, 17, 9, 0);
        assertEquals(0, service.calculate(in, in.plusMinutes(15), rule, false).finalFee());
        assertEquals(3_000, service.calculate(in, in.plusMinutes(15).plusNanos(1), rule, false).finalFee());
        assertEquals(3_000, service.calculate(in, in.plusMinutes(15).plusSeconds(59), rule, false).finalFee());
    }

    @Test
    void roundsUpToFullHourAndAppliesMinimumOneHour() {
        PricingRule rule = new PricingRule(VehicleType.MOTORBIKE, 5_000, 0, 10_000, 50_000, 120_000);
        LocalDateTime in = LocalDateTime.of(2026, 11, 17, 8, 0);

        FeeBreakdown f1 = service.calculate(in, in.plusMinutes(5), rule, false);
        assertEquals(1, f1.billableHours());
        assertEquals(5_000, f1.finalFee());

        FeeBreakdown f2 = service.calculate(in, in.plusMinutes(61), rule, false);
        assertEquals(2, f2.billableHours());
        assertEquals(10_000, f2.finalFee());
    }

    @Test
    void appliesFreeMinutesWhenConfigured() {
        PricingRule rule = new PricingRule(VehicleType.MOTORBIKE, 3_000, 15, 5_000, 35_000, 80_000);
        LocalDateTime in = LocalDateTime.of(2026, 11, 17, 9, 0);

        FeeBreakdown free = service.calculate(in, in.plusMinutes(15), rule, false);
        assertEquals(0, free.finalFee());

        FeeBreakdown paid = service.calculate(in, in.plusMinutes(16), rule, false);
        assertEquals(3_000, paid.finalFee());
    }

    @Test
    void appliesOvernightSurchargeAndDailyCap() {
        PricingRule rule = new PricingRule(VehicleType.CAR, 20_000, 0, 50_000, 200_000, 1_200_000);
        LocalDateTime in = LocalDateTime.of(2026, 11, 17, 22, 0);
        LocalDateTime out = LocalDateTime.of(2026, 11, 18, 2, 0); // 4 hours, 1 overnight -> 80k + 50k = 130k

        FeeBreakdown overnight = service.calculate(in, out, rule, false);
        assertEquals(50_000, overnight.overnightFee());
        assertEquals(130_000, overnight.finalFee());
        assertFalse(overnight.dailyCapApplied());

        // 15 hours + overnight -> 300k + 50k = 350k -> capped at 200k/day
        FeeBreakdown capped = service.calculate(in, in.plusHours(15), rule, false);
        assertTrue(capped.dailyCapApplied());
        assertEquals(200_000, capped.finalFee());
    }

    @Test
    void monthlyPassIsAlwaysFree() {
        PricingRule rule = new PricingRule(VehicleType.CAR, 20_000, 0, 50_000, 200_000, 1_200_000);
        LocalDateTime in = LocalDateTime.of(2026, 11, 17, 7, 0);

        FeeBreakdown pass = service.calculate(in, in.plusHours(10), rule, true);
        assertTrue(pass.monthlyPassApplied());
        assertEquals(0, pass.finalFee());
    }
}
