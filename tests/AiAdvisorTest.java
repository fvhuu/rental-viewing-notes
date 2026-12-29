import com.kevin.rentalnotes.AiAdvisor;
import com.kevin.rentalnotes.RentalHome;

import java.util.Collections;

public final class AiAdvisorTest {
    public static void main(String[] args) {
        RentalHome h = new RentalHome();
        h.title = "测试房源";
        h.area = "朝阳区";
        h.address = "某小区 1 号楼 101";
        h.contact = "张三 13800000000";
        h.rent = 4200;
        h.agencyFee = 2100;
        h.checklist.put("noise", 2);
        String[][] ratings = {{"light", "采光通风"}};
        String[][] checklist = {{"noise", "临街/邻居噪音"}, {"ownership", "房产证与房东身份"}};
        String prompt = AiAdvisor.buildPrompt(
                Collections.singletonList(h), h, "值得租吗？", ratings, checklist);
        if (!prompt.contains("测试房源")) throw new AssertionError("title missing");
        if (!prompt.contains("临街/邻居噪音")) throw new AssertionError("issue missing");
        if (prompt.contains("13800000000")) throw new AssertionError("contact leaked");
        if (prompt.contains("101")) throw new AssertionError("exact address leaked");
        String advice = AiAdvisor.ruleAdvice(
                Collections.singletonList(h), h, ratings, checklist);
        if (!advice.contains("本地规则建议")) throw new AssertionError("rule advice missing");
        System.out.println("AiAdvisorTest passed");
    }
}
