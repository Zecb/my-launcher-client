package vurst.visual.client.modules.impl.utility.cacao;

public final class CocoaAgePolicy {
    private CocoaAgePolicy() {}
    public static boolean isMature(int age, int maximumAge) { return maximumAge >= 0 && age == maximumAge; }
}
