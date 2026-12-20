package io.github.kwensiu.dpis.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import io.github.kwensiu.dpis.runtime.probe.CallerTrace;

import org.junit.Test;

import java.util.List;

public class CallerTraceTest {
    @Test
    public void prefersTargetPackageCaller() {
        String caller = CallerTrace.findRelevantCaller(List.of(
                new StackTraceElement("android.view.Display", "getMetrics", "Display.java", 1),
                new StackTraceElement("com.max.xiaoheihe.ui.HomeActivity", "onCreate",
                        "HomeActivity.java", 42)
        ), "com.max.xiaoheihe");

        assertEquals("com.max.xiaoheihe.ui.HomeActivity#onCreate:42", caller);
    }

    @Test
    public void skipsModuleAndFrameworkFrames() {
        String caller = CallerTrace.findRelevantCaller(List.of(
                new StackTraceElement("io.github.kwensiu.dpis.DisplayHookInstaller", "applyDisplayMetrics",
                        "DisplayHookInstaller.kt", 10),
                new StackTraceElement("android.view.Display", "getMetrics", "Display.java", 1),
                new StackTraceElement("java.lang.reflect.Method", "invoke", "Method.java", 2)
        ), "com.max.xiaoheihe");

        assertNull(caller);
    }
}
