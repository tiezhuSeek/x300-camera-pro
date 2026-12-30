package io.github.z905888415_beep.x300camerapro;

import android.opengl.GLES20;
import android.opengl.GLES30;
import android.util.Log;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * 在宿主 OpenGL 上下文里作画时的状态快照器（可复用单实例，避免每帧分配数组与无谓 glGetError 停顿）。
 * 只能在持有当前 EGL 上下文的渲染线程使用。
 */
final class GlState {
    private final int[] program = new int[1], active = new int[1], buffer = new int[1], vao = new int[1], target = new int[1];
    private final int[] texture0 = new int[1], texture1 = new int[1], viewport = new int[4];
    private final float[] clear = new float[4];
    private boolean scissor, blend;

    void save(boolean saveClearAndTex1) {
        scissor = GLES20.glIsEnabled(GLES20.GL_SCISSOR_TEST);
        blend = GLES20.glIsEnabled(GLES20.GL_BLEND);
        GLES20.glGetIntegerv(GLES20.GL_CURRENT_PROGRAM, program, 0);
        GLES20.glGetIntegerv(GLES20.GL_ACTIVE_TEXTURE, active, 0);
        GLES20.glGetIntegerv(GLES20.GL_ARRAY_BUFFER_BINDING, buffer, 0);
        GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, target, 0);
        GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, viewport, 0);
        GLES20.glGetIntegerv(GLES30.GL_VERTEX_ARRAY_BINDING, vao, 0);
        if (saveClearAndTex1) {
            GLES20.glGetFloatv(GLES20.GL_COLOR_CLEAR_VALUE, clear, 0);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
            GLES20.glGetIntegerv(GLES20.GL_TEXTURE_BINDING_2D, texture1, 0);
        }
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glGetIntegerv(GLES20.GL_TEXTURE_BINDING_2D, texture0, 0);
        if (vao[0] != 0) GLES30.glBindVertexArray(0);
    }

    void restore(String who, boolean restoreClearAndTex1, boolean checkError) {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, target[0]);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, buffer[0]);
        if (restoreClearAndTex1) {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture1[0]);
            GLES20.glClearColor(clear[0], clear[1], clear[2], clear[3]);
        }
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture0[0]);
        GLES20.glActiveTexture(active[0]);
        GLES20.glUseProgram(program[0]);
        GLES20.glViewport(viewport[0], viewport[1], viewport[2], viewport[3]);
        if (vao[0] != 0) GLES30.glBindVertexArray(vao[0]);
        toggle(GLES20.GL_SCISSOR_TEST, scissor);
        toggle(GLES20.GL_BLEND, blend);
        if (checkError) drain(who);
    }

    private static void toggle(int cap, boolean on) {
        if (on) GLES20.glEnable(cap); else GLES20.glDisable(cap);
    }

    static void drain(String who) {
        for (int i = 0; i < 8; i++) {
            int error = GLES20.glGetError();
            if (error == GLES20.GL_NO_ERROR) return;
            if (who != null) Log.w("X300Fix", who + ": GL error 0x" + Integer.toHexString(error));
        }
    }

    static int program(String vertex, String fragment) {
        int vs = shader(GLES20.GL_VERTEX_SHADER, vertex);
        int fs = 0;
        int p = 0;
        try {
            fs = shader(GLES20.GL_FRAGMENT_SHADER, fragment);
            p = GLES20.glCreateProgram();
            GLES20.glAttachShader(p, vs);
            GLES20.glAttachShader(p, fs);
            GLES20.glLinkProgram(p);
            int[] ok = new int[1];
            GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0);
            if (ok[0] == 0) {
                String info = GLES20.glGetProgramInfoLog(p);
                GLES20.glDeleteProgram(p);
                p = 0;
                throw new IllegalStateException("link: " + info);
            }
            return p;
        } finally {
            if (vs != 0) GLES20.glDeleteShader(vs);
            if (fs != 0) GLES20.glDeleteShader(fs);
        }
    }

    private static int shader(int type, String source) {
        int id = GLES20.glCreateShader(type);
        GLES20.glShaderSource(id, source);
        GLES20.glCompileShader(id);
        int[] ok = new int[1];
        GLES20.glGetShaderiv(id, GLES20.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) {
            String info = GLES20.glGetShaderInfoLog(id);
            GLES20.glDeleteShader(id);
            throw new IllegalStateException("shader: " + info);
        }
        return id;
    }

    /** 顶点表：每个顶点四个数 x, y, u, v。 */
    static int vertices(float[] points) {
        FloatBuffer data = ByteBuffer.allocateDirect(points.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        data.put(points).position(0);
        int[] id = new int[1];
        GLES20.glGenBuffers(1, id, 0);
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, id[0]);
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, points.length * 4, data, GLES20.GL_STATIC_DRAW);
        return id[0];
    }

    /** 使用已缓存的 aPos 属性句柄绘制四个顶点，避免每帧 glGetAttribLocation。 */
    static void quad(int positionLoc, int buffer, int first) {
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, buffer);
        GLES20.glEnableVertexAttribArray(positionLoc);
        GLES20.glVertexAttribPointer(positionLoc, 4, GLES20.GL_FLOAT, false, 0, 0);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, first, 4);
        GLES20.glDisableVertexAttribArray(positionLoc);
    }

    /** 新建并绑定一张线性采样、边缘不重复的贴图。 */
    static int texture() {
        int[] id = new int[1];
        GLES20.glGenTextures(1, id, 0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id[0]);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        return id[0];
    }
}
