package io.github.z905888415_beep.x300camerapro;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 模块运行时健康度与能力汇总，便于在 logcat 与设置页「读取核对」中直接核查各子模块生效状态。
 */
final class HealthReport {
    private static final Map<String, String> ITEMS = new LinkedHashMap<>();

    private HealthReport() {}

    static synchronized void put(String key, String value) {
        if (key == null || value == null) return;
        ITEMS.put(key, value);
    }

    static synchronized void reset() {
        ITEMS.clear();
    }

    static synchronized String format() {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : ITEMS.entrySet()) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        return sb.toString();
    }

    static void emit() {
        String line = format();
        if (!line.isEmpty()) Trace.i("HEALTH " + line);
    }
}
