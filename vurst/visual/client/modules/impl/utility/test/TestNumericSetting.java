package vurst.visual.client.modules.impl.utility.test;

import vurst.visual.client.modules.api.setting.impl.StringSetting;

/** A text-backed setting that accepts digits only, allowing an exact integer price. */
public final class TestNumericSetting extends StringSetting {
    private final long defaultValue;

    public TestNumericSetting(String name, long defaultValue) {
        super(name, Long.toString(Math.max(1L, defaultValue)), 18);
        this.defaultValue = Math.max(1L, defaultValue);
    }

    @Override
    public void setValue(String value) {
        StringBuilder digits = new StringBuilder();
        if (value != null) {
            for (int i = 0; i < value.length() && digits.length() < 18; i++) {
                char character = value.charAt(i);
                if (Character.isDigit(character)) digits.append(character);
            }
        }
        super.setValue(digits.toString());
    }

    public long getLong() {
        String value = getValue();
        if (value == null || value.isEmpty()) return defaultValue;
        try {
            return Math.max(1L, Long.parseLong(value));
        } catch (NumberFormatException ignored) {
            return defaultValue;
        }
    }
}
