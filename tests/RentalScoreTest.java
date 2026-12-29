import com.kevin.rentalnotes.RentalHome;
import com.kevin.rentalnotes.RentalScore;

public final class RentalScoreTest {
    public static void main(String[] args) {
        RentalHome h = new RentalHome();
        h.rent = 4200;
        h.depositMonths = 1;
        h.paymentMonths = 3;
        h.agencyFee = 2100;
        h.propertyFeeMonthly = 180;
        h.utilitiesMonthly = 260;
        h.commuteCostMonthly = 220;
        h.areaSqm = 48;
        h.ratings.put("light", 5);
        h.ratings.put("quiet", 4);
        h.checklist.put("noise", 1);
        h.checklist.put("ownership", 2);

        RentalScore s = RentalScore.evaluate(h, 7, 24);
        assertClose(5035, s.monthlyEquivalent);
        assertClose(18900, s.firstOutlay);
        assertClose(87.5, s.rentPerSqm);
        if (s.issueCount != 1) throw new AssertionError("issue count");
        if (s.score <= 0 || s.score > 100) throw new AssertionError("score range");

        RentalHome empty = new RentalHome();
        RentalScore emptyScore = RentalScore.evaluate(empty, 7, 24);
        if (emptyScore.score != 0) throw new AssertionError("empty score");
        if (!"待看房".equals(emptyScore.grade)) throw new AssertionError("empty grade");
        System.out.println("RentalScoreTest passed");
    }

    private static void assertClose(double expected, double actual) {
        if (Math.abs(expected - actual) > 0.001) {
            throw new AssertionError(expected + " != " + actual);
        }
    }
}
