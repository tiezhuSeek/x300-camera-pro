package io.github.z905888415_beep.x300camerapro;

/**
 * 桌面 JVM 单元测试（构建期由 build.py 自动执行）：
 * 覆盖 Options 配置编解码、ModelNameFix 品牌拼接、BorderPainter 单遍旋转与 HDR(HLG/PQ) 色调映射、
 * VideoPipelineSession 状态机与 HealthReport 汇总输出。
 */
public final class UnitTests {
    private static int passed;

    private static void assertEq(String label, Object expected, Object actual) {
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError(label + ": expected=" + expected + " actual=" + actual);
        }
        passed++;
    }

    private static void assertTrue(String label, boolean cond) {
        if (!cond) throw new AssertionError(label + " failed");
        passed++;
    }

    public static void main(String[] args) {
        testOptions();
        testModelName();
        testBorderRotationAndTone();
        testVideoPipelineSession();
        testHealthReport();
        System.out.println("PASS UnitTests (" + passed + " assertions)");
    }

    private static void testOptions() {
        String p = Options.pack(123456789L, Options.RECOMMENDED);
        assertEq("pack/bits recommended", Options.RECOMMENDED, Options.bits(p));
        assertEq("pack/bits zero", 0, Options.bits(Options.pack(1L, 0)));
        assertEq("invalid pattern", 0, Options.bits("bad:123"));
        assertEq("unknown bit rejected", 0, Options.bits("100:4096"));
        assertEq("cleanModel null", "", Options.cleanModel(null));
        assertEq("cleanModel whitespace", "vivo X300 Pro", Options.cleanModel("  vivo\tX300\nPro  "));
        assertEq("cleanModel truncate", "123456789012345", Options.cleanModel("1234567890123456789"));
    }

    private static void testModelName() {
        assertTrue("branded true", ModelNameFix.isBranded("vivo X300 Ultra"));
        assertTrue("branded case-insensitive", ModelNameFix.isBranded("VIVO X500"));
        assertTrue("branded false", !ModelNameFix.isBranded("X300 Ultra"));
        assertEq("shown adds brand", "vivo X300 Ultra", ModelNameFix.shown("X300 Ultra"));
        assertEq("shown keeps brand", "vivo X300 Pro", ModelNameFix.shown("vivo X300 Pro"));
    }

    private static void testBorderRotationAndTone() {
        // 3x2 upright image:
        // Top    (uy=0): A(1) B(2) C(3)   -> stored in GL glReadPixels at srcY=1
        // Bottom (uy=1): D(4) E(5) F(6)   -> stored in GL glReadPixels at srcY=0
        int w = 3, h = 2;
        byte[] gl = new byte[w * h * 4];
        int[][] rowsGl = {
            {4, 5, 6}, // srcY = 0 (bottom)
            {1, 2, 3}  // srcY = 1 (top)
        };
        for (int sy = 0; sy < h; sy++) {
            for (int sx = 0; sx < w; sx++) {
                int off = (sy * w + sx) * 4;
                int v = rowsGl[sy][sx];
                gl[off] = (byte) v;
                gl[off + 1] = (byte) (v * 10);
                gl[off + 2] = (byte) (v * 20);
                gl[off + 3] = (byte) 255;
            }
        }
        // rot=0 -> [[1,2,3], [4,5,6]]
        assertGrid("rot0", gl, w, h, 0, new int[][]{{1, 2, 3}, {4, 5, 6}});
        // rot=90 CW -> [[4,1], [5,2], [6,3]]
        assertGrid("rot90", gl, w, h, 90, new int[][]{{4, 1}, {5, 2}, {6, 3}});
        // rot=180 -> [[6,5,4], [3,2,1]]
        assertGrid("rot180", gl, w, h, 180, new int[][]{{6, 5, 4}, {3, 2, 1}});
        // rot=270 CW -> [[3,6], [2,5], [1,4]]
        assertGrid("rot270", gl, w, h, 270, new int[][]{{3, 6}, {2, 5}, {1, 4}});

        // HLG & PQ Tone monotonicity and endpoints
        BorderPainter.Tone t = BorderPainter.Tone.INSTANCE;
        int hlgBlk = t.mapHlg(0) & 0xFF;
        int hlgWht = t.mapHlg(1023 | (1023 << 10) | (1023 << 20)) & 0xFF;
        assertEq("HLG black", 0, hlgBlk);
        assertTrue("HLG white >= 253", hlgWht >= 253);
        int prev = -1;
        for (int i = 0; i <= 1023; i += 16) {
            int cur = (t.mapHlg(i | (i << 10) | (i << 20)) >>> 16) & 0xFF;
            assertTrue("HLG monotonic at " + i, cur >= prev);
            prev = cur;
        }
        int pqBlk = t.mapPq(0) & 0xFF;
        int pqWht = t.mapPq(1023 | (1023 << 10) | (1023 << 20)) & 0xFF;
        assertEq("PQ black", 0, pqBlk);
        assertTrue("PQ white == 255", pqWht == 255);
        prev = -1;
        for (int i = 0; i <= 1023; i += 16) {
            int cur = (t.mapPq(i | (i << 10) | (i << 20)) >>> 16) & 0xFF;
            assertTrue("PQ monotonic at " + i, cur >= prev);
            prev = cur;
        }
    }

    private static void assertGrid(String name, byte[] gl, int w, int h, int rot, int[][] expected) {
        int outH = expected.length, outW = expected[0].length;
        int[] row = new int[outW];
        for (int dy = 0; dy < outH; dy++) {
            BorderPainter.renderRow(gl, w, h, rot, false, false, dy, row);
            for (int dx = 0; dx < outW; dx++) {
                int r = (row[dx] >>> 16) & 0xFF;
                int g = (row[dx] >>> 8) & 0xFF;
                int b = row[dx] & 0xFF;
                int a = (row[dx] >>> 24) & 0xFF;
                int exp = expected[dy][dx];
                assertEq(name + "(" + dx + "," + dy + ").a", 255, a);
                assertEq(name + "(" + dx + "," + dy + ").r", exp, r);
                assertEq(name + "(" + dx + "," + dy + ").g", exp * 10, g);
                assertEq(name + "(" + dx + "," + dy + ").b", exp * 20, b);
            }
        }
    }

    private static void testVideoPipelineSession() {
        Object b = new Object();
        VideoPipelineSession.resetAll(b);
        VideoPipelineSession.setLook(null);
        VideoPipelineSession.enterDirect(true);
        assertTrue("direct needsConnect when wantLook", VideoPipelineSession.needsConnect(true));
        assertTrue("direct no disconnect", !VideoPipelineSession.needsDisconnect(false, false));

        VideoPipelineSession.attachEngine(b, false);
        assertTrue("attached ENGINE_LUT", VideoPipelineSession.isEngineAttached());
        assertTrue("no connect when already attached", !VideoPipelineSession.needsConnect(true));
        assertTrue("needsDisconnect back to vivid", VideoPipelineSession.needsDisconnect(false, false));
        assertTrue("no disconnect while bars on", !VideoPipelineSession.needsDisconnect(false, true));
        assertTrue("no snapshot capture when look null & no bars", !VideoPipelineSession.shouldCaptureFromEngine());

        VideoPipelineSession.setRecording(true);
        assertTrue("no disconnect mid-recording", !VideoPipelineSession.needsDisconnect(false, false));
        VideoPipelineSession.setRecording(false);

        VideoPipelineSession.attachEngine(b, true);
        assertTrue("border mode captures from engine", VideoPipelineSession.shouldCaptureFromEngine());
        assertTrue("border mode no disconnect", !VideoPipelineSession.needsDisconnect(false, true));

        VideoPipelineSession.resetAll(b);
        assertTrue("detached after reset", !VideoPipelineSession.isEngineAttached());
    }

    private static void testHealthReport() {
        HealthReport.reset();
        HealthReport.put("tierB", "4/4");
        HealthReport.put("wm", "32/32");
        assertEq("health format", "tierB=4/4 wm=32/32", HealthReport.format());
        HealthReport.reset();
    }
}
