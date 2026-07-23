package vurst.visual.client.modules.impl.utility.cacao;

import com.google.gson.JsonObject;

public final class CacaoStatistics {
    public final Counters cycle = new Counters();
    public final Counters session = new Counters();
    public final Counters allTime = new Counters();
    private long sessionStartedAt;

    public void startSession() { session.clear(); cycle.clear(); sessionStartedAt = System.currentTimeMillis(); }
    public void newCycle() { cycle.clear(); }
    public long runtimeMs() { return sessionStartedAt == 0L ? 0L : System.currentTimeMillis() - sessionStartedAt; }
    public void harvested() { cycle.harvested++; session.harvested++; allTime.harvested++; }
    public void replanted() { cycle.replanted++; session.replanted++; allTime.replanted++; }
    public void collected(int count) { cycle.beansCollected += count; session.beansCollected += count; allTime.beansCollected += count; }
    public void deposited(int count) { cycle.beansDeposited += count; session.beansDeposited += count; allTime.beansDeposited += count; }
    public void error() { cycle.errors++; session.errors++; allTime.errors++; }

    public JsonObject saveAllTime() {
        JsonObject out = new JsonObject();
        out.addProperty("harvested", allTime.harvested); out.addProperty("replanted", allTime.replanted);
        out.addProperty("beansCollected", allTime.beansCollected); out.addProperty("beansDeposited", allTime.beansDeposited);
        out.addProperty("errors", allTime.errors);
        return out;
    }
    public void loadAllTime(JsonObject in) {
        if (in == null) return;
        allTime.harvested = get(in, "harvested"); allTime.replanted = get(in, "replanted");
        allTime.beansCollected = get(in, "beansCollected"); allTime.beansDeposited = get(in, "beansDeposited");
        allTime.errors = get(in, "errors");
    }
    private static long get(JsonObject in, String name) { return in.has(name) ? in.get(name).getAsLong() : 0L; }

    public static final class Counters {
        public long harvested, replanted, beansCollected, beansDeposited, errors;
        void clear() { harvested = replanted = beansCollected = beansDeposited = errors = 0L; }
        public String compact() { return "собрано растений=" + harvested + ", посажено=" + replanted
            + ", бобов подобрано=" + beansCollected + ", выгружено=" + beansDeposited + ", ошибок=" + errors; }
    }
}
