package com.kevin.rentalnotes;

/** Transparent cost and scoring calculations, unit-testable on the JVM. */
public final class RentalScore {
    public static final int CHECK_UNKNOWN = 0;
    public static final int CHECK_GOOD = 1;
    public static final int CHECK_ISSUE = 2;

    public final double monthlyEquivalent;
    public final double firstOutlay;
    public final double annualCashExcludingDeposit;
    public final double rentPerSqm;
    public final int score;
    public final int ratingCount;
    public final int checkedCount;
    public final int issueCount;
    public final String grade;

    private RentalScore(RentalHome h, int ratingTotal, int checklistTotal) {
        monthlyEquivalent = h.rent + h.serviceFeeMonthly + h.propertyFeeMonthly
                + h.utilitiesMonthly + h.otherMonthly + h.commuteCostMonthly
                + h.agencyFee / 12.0;
        firstOutlay = h.rent * Math.max(0, h.paymentMonths)
                + h.rent * Math.max(0, h.depositMonths) + h.agencyFee;
        annualCashExcludingDeposit = (h.rent + h.serviceFeeMonthly + h.propertyFeeMonthly
                + h.utilitiesMonthly + h.otherMonthly + h.commuteCostMonthly) * 12 + h.agencyFee;
        rentPerSqm = h.areaSqm > 0 ? h.rent / h.areaSqm : 0;

        int ratingSum = 0;
        int ratings = 0;
        for (int v : h.ratings.values()) {
            if (v >= 1 && v <= 5) { ratingSum += v; ratings++; }
        }
        ratingCount = ratings;
        int checked = 0;
        int good = 0;
        int issues = 0;
        for (int v : h.checklist.values()) {
            if (v == CHECK_GOOD) { checked++; good++; }
            else if (v == CHECK_ISSUE) { checked++; issues++; }
        }
        checkedCount = checked;
        issueCount = issues;

        double ratingPart = ratings == 0 ? 0 : (ratingSum / (ratings * 5.0)) * 70.0;
        double checklistPart = checked == 0 ? 0 : (good / (double) checked) * 20.0;
        double completeness = 0;
        if (ratingTotal > 0) completeness += Math.min(1, ratings / (double) ratingTotal) * 5.0;
        if (checklistTotal > 0) completeness += Math.min(1, checked / (double) checklistTotal) * 5.0;
        double raw = ratingPart + checklistPart + completeness - issues * 1.5;
        score = (int) Math.round(Math.max(0, Math.min(100, raw)));
        if (ratings == 0 && checked == 0) grade = "待看房";
        else if (score >= 85) grade = "优先考虑";
        else if (score >= 70) grade = "可以候选";
        else if (score >= 55) grade = "谨慎比较";
        else grade = "不太推荐";
    }

    public static RentalScore evaluate(RentalHome home, int ratingTotal, int checklistTotal) {
        return new RentalScore(home, ratingTotal, checklistTotal);
    }
}
