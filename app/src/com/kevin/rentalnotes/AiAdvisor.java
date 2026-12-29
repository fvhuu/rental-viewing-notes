package com.kevin.rentalnotes;

import java.util.List;
import java.util.Locale;

/** Builds privacy-conscious prompts and a deterministic fallback advice. */
public final class AiAdvisor {
    public static final String SYSTEM_PROMPT =
            "你是一名谨慎的中国租房顾问。只能根据用户提供的看房记录分析，不要编造未提供的信息。"
                    + "先给结论，再列主要理由、风险和下一步行动。涉及合同、产权、押金和租金贷时，"
                    + "提醒用户核对原件和合同条款，不冒充律师。回答用简体中文，简洁、具体、可执行。"
                    + "不要输出思考过程。";

    private AiAdvisor() { }

    public static String buildPrompt(List<RentalHome> homes, RentalHome focus,
                                     String question, String[][] ratings, String[][] checklist) {
        StringBuilder sb = new StringBuilder();
        sb.append("用户问题：").append(question == null || question.trim().isEmpty()
                ? "请综合分析这些房源，给出选择建议、议价点和签约前必须确认的事项。" : question.trim());
        sb.append("\n\n看房记录如下（已省略联系人电话和详细门牌）：\n");
        int index = 1;
        for (RentalHome h : homes) {
            if (focus != null && h != focus) continue;
            RentalScore s = RentalScore.evaluate(h, ratings.length, checklist.length);
            sb.append("\n【房源").append(index++).append("】")
                    .append(empty(h.title, "未命名房源"))
                    .append("，状态：").append(empty(h.status, "未填"))
                    .append("，综合分：").append(s.score).append("（").append(s.grade).append("）\n");
            appendField(sb, "区域", h.area);
            appendField(sb, "户型", h.layout);
            appendField(sb, "楼层", h.floor);
            appendField(sb, "朝向", h.orientation);
            appendField(sb, "可入住", h.availableDate);
            sb.append("月租金：").append(money(h.rent)).append("元；真实月成本约")
                    .append(money(s.monthlyEquivalent)).append("元；首笔约")
                    .append(money(s.firstOutlay)).append("元；年支出(不含押金)约")
                    .append(money(s.annualCashExcludingDeposit)).append("元");
            if (s.rentPerSqm > 0) sb.append("；租金单价约").append(money(s.rentPerSqm)).append("元/㎡/月");
            sb.append("\n押金：").append(num(h.depositMonths)).append("个月；预付：")
                    .append(num(h.paymentMonths)).append("个月；中介费：").append(money(h.agencyFee))
                    .append("元；服务费：").append(money(h.serviceFeeMonthly))
                    .append("元/月；物业：").append(money(h.propertyFeeMonthly))
                    .append("元/月；水电估算：").append(money(h.utilitiesMonthly))
                    .append("元/月；通勤：").append(h.commuteMinutes > 0 ? h.commuteMinutes + "分钟" : "未填")
                    .append("，通勤费").append(money(h.commuteCostMonthly)).append("元/月\n");
            sb.append("评分：");
            boolean anyRating = false;
            for (String[] rating : ratings) {
                Integer v = h.ratings.get(rating[0]);
                if (v != null && v > 0) {
                    if (anyRating) sb.append("、");
                    sb.append(rating[1]).append(v).append("/5");
                    anyRating = true;
                }
            }
            if (!anyRating) sb.append("未评分");
            sb.append("\n清单有问题：");
            String issues = labels(h, checklist, RentalScore.CHECK_ISSUE);
            sb.append(issues.isEmpty() ? "无已标记问题" : issues);
            sb.append("\n清单未查：");
            String unknown = labels(h, checklist, RentalScore.CHECK_UNKNOWN);
            sb.append(unknown.isEmpty() ? "无" : unknown);
            appendField(sb, "\n优点", h.pros);
            appendField(sb, "缺点", h.cons);
            appendField(sb, "待问问题", h.questions);
            appendField(sb, "备注", h.notes);
            sb.append("\n");
        }
        sb.append("\n请按以下结构回答：\n1. 结论\n2. 选择/淘汰理由\n3. 议价点和可争取条件\n"
                + "4. 签约前必须确认\n5. 如果只能选一套，选哪套以及前提条件。");
        return sb.toString();
    }

    public static String ruleAdvice(List<RentalHome> homes, RentalHome focus,
                                    String[][] ratings, String[][] checklist) {
        RentalHome best = null;
        RentalScore bestScore = null;
        for (RentalHome h : homes) {
            if (focus != null && h != focus) continue;
            if (focus == null && "淘汰".equals(h.status)) continue;
            RentalScore s = RentalScore.evaluate(h, ratings.length, checklist.length);
            if (best == null || s.score > bestScore.score) {
                best = h;
                bestScore = s;
            }
        }
        if (best == null) return "还没有可分析的房源。先新增并记录一套房源。";
        String issues = labels(best, checklist, RentalScore.CHECK_ISSUE);
        String unknown = labels(best, checklist, RentalScore.CHECK_UNKNOWN);
        StringBuilder sb = new StringBuilder();
        sb.append("本地规则建议（未使用大模型）\n\n");
        sb.append("优先考虑：").append(empty(best.title, "未命名房源"))
                .append("，综合分 ").append(bestScore.score).append("，").append(bestScore.grade).append("。\n");
        sb.append("真实月成本约 ").append(money(bestScore.monthlyEquivalent))
                .append(" 元，首笔约 ").append(money(bestScore.firstOutlay)).append(" 元。\n");
        if (!issues.isEmpty()) sb.append("已发现问题：").append(issues).append("。这些应成为议价点或淘汰理由。\n");
        if (!unknown.isEmpty()) sb.append("签约前必须补查：").append(unknown).append("。\n");
        sb.append("议价顺序：先争取月租或免中介费，其次押一付一、起租日宽限、家电维修和退押金时限。\n");
        sb.append("签约底线：核对产权/授权，拒绝租金贷，写清押金退还、水电计价、表底读数、家具清单和提前退租责任。");
        return sb.toString();
    }

    private static String labels(RentalHome h, String[][] checklist, int state) {
        StringBuilder sb = new StringBuilder();
        for (String[] item : checklist) {
            Integer v = h.checklist.get(item[0]);
            int actual = v == null ? RentalScore.CHECK_UNKNOWN : v;
            if (actual == state) {
                if (sb.length() > 0) sb.append("、");
                sb.append(item[1]);
            }
        }
        return sb.toString();
    }

    private static void appendField(StringBuilder sb, String label, String value) {
        if (value != null && !value.trim().isEmpty()) {
            sb.append(label).append("：").append(value.trim()).append("\n");
        }
    }

    private static String empty(String value, String fallback) {
        return value == null || value.trim().isEmpty() ? fallback : value.trim();
    }

    private static String money(double v) {
        return String.format(Locale.CHINA, "%.0f", v);
    }

    private static String num(double v) {
        if (Math.abs(v - Math.round(v)) < 0.001) return String.valueOf(Math.round(v));
        return String.format(Locale.CHINA, "%.1f", v);
    }
}
