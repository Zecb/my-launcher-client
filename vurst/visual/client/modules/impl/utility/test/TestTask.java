package vurst.visual.client.modules.impl.utility.test;

/** Extension point for the additional stages planned for Test. */
@FunctionalInterface
public interface TestTask {
    boolean run();
}
