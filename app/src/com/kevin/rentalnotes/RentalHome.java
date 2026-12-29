package com.kevin.rentalnotes;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** One rental viewing record. Stored locally as JSON. */
public class RentalHome {
    public String id = UUID.randomUUID().toString();
    public long createdAt = System.currentTimeMillis();
    public long updatedAt = createdAt;
    public String title = "";
    public String area = "";
    public String address = "";
    public String source = "";
    public String contact = "";
    public String layout = "";
    public String floor = "";
    public String orientation = "";
    public String availableDate = "";
    public String status = "待看";
    public String pros = "";
    public String cons = "";
    public String questions = "";
    public String notes = "";

    public double rent;
    public double depositMonths = 1;
    public double paymentMonths = 3;
    public double agencyFee;
    public double serviceFeeMonthly;
    public double propertyFeeMonthly;
    public double utilitiesMonthly;
    public double otherMonthly;
    public double commuteCostMonthly;
    public double areaSqm;
    public int commuteMinutes;

    public final Map<String, Integer> ratings = new HashMap<>();
    public final Map<String, Integer> checklist = new HashMap<>();
    public final List<String> photos = new ArrayList<>();

    public JSONObject toJson() throws Exception {
        JSONObject o = new JSONObject();
        o.put("id", id); o.put("createdAt", createdAt); o.put("updatedAt", updatedAt);
        o.put("title", title); o.put("area", area); o.put("address", address);
        o.put("source", source); o.put("contact", contact); o.put("layout", layout);
        o.put("floor", floor); o.put("orientation", orientation);
        o.put("availableDate", availableDate); o.put("status", status);
        o.put("pros", pros); o.put("cons", cons); o.put("questions", questions); o.put("notes", notes);
        o.put("rent", rent); o.put("depositMonths", depositMonths); o.put("paymentMonths", paymentMonths);
        o.put("agencyFee", agencyFee); o.put("serviceFeeMonthly", serviceFeeMonthly);
        o.put("propertyFeeMonthly", propertyFeeMonthly); o.put("utilitiesMonthly", utilitiesMonthly);
        o.put("otherMonthly", otherMonthly); o.put("commuteCostMonthly", commuteCostMonthly);
        o.put("areaSqm", areaSqm); o.put("commuteMinutes", commuteMinutes);
        JSONObject r = new JSONObject();
        for (Map.Entry<String, Integer> e : ratings.entrySet()) r.put(e.getKey(), e.getValue());
        o.put("ratings", r);
        JSONObject c = new JSONObject();
        for (Map.Entry<String, Integer> e : checklist.entrySet()) c.put(e.getKey(), e.getValue());
        o.put("checklist", c);
        JSONArray p = new JSONArray();
        for (String photo : photos) p.put(photo);
        o.put("photos", p);
        return o;
    }

    public static RentalHome fromJson(JSONObject o) {
        RentalHome h = new RentalHome();
        h.id = o.optString("id", h.id);
        h.createdAt = o.optLong("createdAt", h.createdAt);
        h.updatedAt = o.optLong("updatedAt", h.updatedAt);
        h.title = o.optString("title", ""); h.area = o.optString("area", "");
        h.address = o.optString("address", ""); h.source = o.optString("source", "");
        h.contact = o.optString("contact", ""); h.layout = o.optString("layout", "");
        h.floor = o.optString("floor", ""); h.orientation = o.optString("orientation", "");
        h.availableDate = o.optString("availableDate", ""); h.status = o.optString("status", "待看");
        h.pros = o.optString("pros", ""); h.cons = o.optString("cons", "");
        h.questions = o.optString("questions", ""); h.notes = o.optString("notes", "");
        h.rent = o.optDouble("rent", 0); h.depositMonths = o.optDouble("depositMonths", 1);
        h.paymentMonths = o.optDouble("paymentMonths", 3); h.agencyFee = o.optDouble("agencyFee", 0);
        h.serviceFeeMonthly = o.optDouble("serviceFeeMonthly", 0);
        h.propertyFeeMonthly = o.optDouble("propertyFeeMonthly", 0);
        h.utilitiesMonthly = o.optDouble("utilitiesMonthly", 0);
        h.otherMonthly = o.optDouble("otherMonthly", 0);
        h.commuteCostMonthly = o.optDouble("commuteCostMonthly", 0);
        h.areaSqm = o.optDouble("areaSqm", 0); h.commuteMinutes = o.optInt("commuteMinutes", 0);
        JSONObject r = o.optJSONObject("ratings");
        if (r != null) {
            Iterator<String> keys = r.keys();
            while (keys.hasNext()) { String k = keys.next(); h.ratings.put(k, r.optInt(k, 0)); }
        }
        JSONObject c = o.optJSONObject("checklist");
        if (c != null) {
            Iterator<String> keys = c.keys();
            while (keys.hasNext()) { String k = keys.next(); h.checklist.put(k, c.optInt(k, 0)); }
        }
        JSONArray p = o.optJSONArray("photos");
        if (p != null) for (int i = 0; i < p.length(); i++) h.photos.add(p.optString(i));
        return h;
    }

    public RentalHome copyForDuplicate() throws Exception {
        RentalHome copy = fromJson(toJson());
        copy.id = UUID.randomUUID().toString();
        copy.createdAt = System.currentTimeMillis();
        copy.updatedAt = copy.createdAt;
        copy.title = (title == null || title.isEmpty() ? "未命名房源" : title) + "（副本）";
        copy.photos.clear();
        return copy;
    }
}
