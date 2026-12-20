package io.github.kwensiu.dpis.runtime.font;

import static io.github.kwensiu.dpis.runtime.font.FlutterSettingsFontHookInstaller.EPSILON;

import android.util.DisplayMetrics;

import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class FlutterSettingsMessage {
    static final String MESSAGE_BUILDER_CLASS = "io.flutter.embedding.engine.systemchannels.SettingsChannel$MessageBuilder";
    static final String SETTINGS_CHANNEL_CLASS = "io.flutter.embedding.engine.systemchannels.SettingsChannel";
    static final String FLUTTER_VIEW_CLASS = "io.flutter.embedding.android.FlutterView";
    static final String FLUTTER_FRAGMENT_CLASS = "io.flutter.embedding.android.FlutterFragment";
    static final String FLUTTER_JNI_CLASS = "io.flutter.embedding.engine.FlutterJNI";
    static final String SETTINGS_CHANNEL_NAME = "flutter/settings";
    private static final String TEXT_SCALE_FACTOR_KEY = "textScaleFactor";
    private static final Pattern TEXT_SCALE_FACTOR_PATTERN = Pattern.compile(
            "(\"" + TEXT_SCALE_FACTOR_KEY + "\"\\s*:\\s*)(-?\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?)");

    static DisplayMetrics cloneWithTargetScaledDensity(DisplayMetrics metrics,
                                                       float targetFontScale) {
        DisplayMetrics adjusted = new DisplayMetrics();
        copyDisplayMetrics(metrics, adjusted);
        float density = adjusted.density > 0f
                ? adjusted.density
                : adjusted.densityDpi / (float) DisplayMetrics.DENSITY_DEFAULT;
        if (density <= 0f) {
            return adjusted;
        }
        adjusted.scaledDensity = density * targetFontScale;
        return adjusted;
    }

    private static void copyDisplayMetrics(DisplayMetrics source, DisplayMetrics target) {
        target.widthPixels = source.widthPixels;
        target.heightPixels = source.heightPixels;
        target.density = source.density;
        target.densityDpi = source.densityDpi;
        target.scaledDensity = source.scaledDensity;
        target.xdpi = source.xdpi;
        target.ydpi = source.ydpi;
    }

    static boolean isMessageBuilderClass(String className) {
        return MESSAGE_BUILDER_CLASS.equals(className);
    }

    static boolean isSettingsChannelClass(String className) {
        return SETTINGS_CHANNEL_CLASS.equals(className);
    }

    static boolean isFlutterViewClass(String className) {
        return FLUTTER_VIEW_CLASS.equals(className);
    }

    static boolean isFlutterFragmentClass(String className) {
        return FLUTTER_FRAGMENT_CLASS.equals(className);
    }

    static boolean isFlutterJniClass(String className) {
        return FLUTTER_JNI_CLASS.equals(className);
    }

    static boolean isFlutterSemanticClass(String className) {
        return isMessageBuilderClass(className)
                || isSettingsChannelClass(className)
                || isFlutterViewClass(className)
                || isFlutterFragmentClass(className)
                || isFlutterJniClass(className);
    }

    static boolean isFlutterEngineTypeName(String className) {
        return "io.flutter.embedding.engine.FlutterEngine".equals(className);
    }

    static boolean isSetTextScaleFactorMethod(Method method) {
        if (method == null || !"setTextScaleFactor".equals(method.getName())) {
            return false;
        }
        Class<?>[] parameterTypes = method.getParameterTypes();
        return parameterTypes.length == 1 && parameterTypes[0] == float.class;
    }

    static boolean isSetDisplayMetricsMethod(Method method) {
        if (method == null || !"setDisplayMetrics".equals(method.getName())) {
            return false;
        }
        Class<?>[] parameterTypes = method.getParameterTypes();
        return parameterTypes.length == 1 && parameterTypes[0] == DisplayMetrics.class;
    }

    static boolean isPlatformMessageDispatchMethod(Method method) {
        if (method == null) {
            return false;
        }
        String name = method.getName();
        if (!"dispatchPlatformMessage".equals(name)
                && !"nativeDispatchPlatformMessage".equals(name)) {
            return false;
        }
        boolean hasChannel = false;
        boolean hasBuffer = false;
        Class<?>[] parameterTypes = method.getParameterTypes();
        for (Class<?> parameterType : parameterTypes) {
            hasChannel |= parameterType == String.class;
            hasBuffer |= parameterType == ByteBuffer.class;
        }
        return hasChannel && hasBuffer;
    }

    static ByteBuffer replaceSettingsTextScaleFactor(ByteBuffer buffer,
                                                     int position,
                                                     float targetFontScale) {
        if (buffer == null || position <= 0) {
            return null;
        }
        int length = Math.min(position, buffer.capacity());
        if (length <= 0) {
            return null;
        }
        byte[] bytes = new byte[length];
        ByteBuffer duplicate = buffer.duplicate();
        duplicate.position(0);
        duplicate.limit(length);
        duplicate.get(bytes);
        String json = new String(bytes, StandardCharsets.UTF_8);
        String adjustedJson = rewriteTextScaleFactor(json, targetFontScale);
        if (adjustedJson == null) {
            return null;
        }
        byte[] adjustedBytes = adjustedJson.getBytes(StandardCharsets.UTF_8);
        ByteBuffer adjusted = ByteBuffer.allocateDirect(adjustedBytes.length);
        adjusted.put(adjustedBytes);
        adjusted.flip();
        return adjusted;
    }

    private static String rewriteTextScaleFactor(String json, float targetFontScale) {
        if (json == null) {
            return null;
        }
        String trimmed = json.trim();
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) {
            return null;
        }
        Matcher matcher = TEXT_SCALE_FACTOR_PATTERN.matcher(json);
        if (matcher.find()) {
            try {
                double current = Double.parseDouble(matcher.group(2));
                if (Double.isFinite(current) && Math.abs(current - targetFontScale) < EPSILON) {
                    return null;
                }
            } catch (NumberFormatException ignored) {
                // Replace malformed numeric-looking values below.
            }
            return matcher.replaceFirst(Matcher.quoteReplacement(
                    matcher.group(1) + formatScale(targetFontScale)));
        }
        int insertAt = json.lastIndexOf('}');
        if (insertAt < 0) {
            return null;
        }
        String prefix = json.substring(0, insertAt).trim();
        String separator = prefix.length() > 1 ? "," : "";
        return json.substring(0, insertAt) + separator + "\""
                + TEXT_SCALE_FACTOR_KEY + "\":" + formatScale(targetFontScale)
                + json.substring(insertAt);
    }

    private static String formatScale(float targetFontScale) {
        if (Math.abs(targetFontScale - Math.round(targetFontScale)) < EPSILON) {
            return Integer.toString(Math.round(targetFontScale));
        }
        return Float.toString(targetFontScale);
    }

    static PlatformMessageIndexes findPlatformMessageIndexes(List<Object> args) {
        if (args == null || args.isEmpty()) {
            return null;
        }
        int channelIndex = -1;
        int bufferIndex = -1;
        int positionIndex = -1;
        for (int i = 0; i < args.size(); i++) {
            Object arg = args.get(i);
            if (channelIndex < 0 && arg instanceof String) {
                channelIndex = i;
            } else if (channelIndex >= 0 && bufferIndex < 0 && arg instanceof ByteBuffer) {
                bufferIndex = i;
            } else if (bufferIndex >= 0 && positionIndex < 0 && arg instanceof Integer) {
                positionIndex = i;
                break;
            }
        }
        if (channelIndex < 0 || bufferIndex < 0 || positionIndex < 0) {
            return null;
        }
        return new PlatformMessageIndexes(channelIndex, bufferIndex, positionIndex);
    }

    record PlatformMessageIndexes(int channelIndex, int bufferIndex, int positionIndex) {
    }
}
