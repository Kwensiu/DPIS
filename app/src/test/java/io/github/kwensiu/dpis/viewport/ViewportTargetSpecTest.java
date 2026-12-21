package io.github.kwensiu.dpis.viewport;

import io.github.kwensiu.dpis.viewport.ViewportTargetSpec;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ViewportTargetSpecTest {
    @Test
    public void relativeScaleUsesMilliPercentFingerprint() {
        ViewportTargetSpec spec = ViewportTargetSpec.relativeScale(106000);

        assertTrue(spec.isRelativeScale());
        assertEquals(106000, spec.scaleMilliPercent());
        assertEquals("r29sg", spec.fingerprint());
    }

    @Test
    public void absoluteDpUsesAbsoluteFingerprint() {
        ViewportTargetSpec spec = ViewportTargetSpec.absoluteDp(900);

        assertTrue(spec.isAbsoluteDp());
        assertEquals(900, spec.absoluteWidthDp());
        assertEquals("ap0", spec.fingerprint());
    }

    @Test
    public void rejectsOutOfRangeRelativeScale() {
        assertFalse(ViewportTargetSpec.relativeScale(29900).isEnabled());
        assertFalse(ViewportTargetSpec.relativeScale(300001).isEnabled());
    }

    @Test
    public void acceptsUpdatedRelativeScaleRange() {
        assertTrue(ViewportTargetSpec.relativeScale(30000).isEnabled());
        assertTrue(ViewportTargetSpec.relativeScale(300000).isEnabled());
    }

    @Test
    public void offAndInvalidAbsoluteWidthsHaveNoActiveValue() {
        ViewportTargetSpec off = ViewportTargetSpec.off();

        assertFalse(off.isEnabled());
        assertEquals(0, off.activeValue());
        assertEquals("off", off.fingerprint());
        assertEquals("off", off.toString());
        assertFalse(ViewportTargetSpec.absoluteDp(0).isEnabled());
        assertFalse(ViewportTargetSpec.absoluteDp(-1).isEnabled());
    }

    @Test
    public void valueEqualityHashCodeAndFormattingFollowTheNormalizedTarget() {
        ViewportTargetSpec first = ViewportTargetSpec.relativeScale(120000);
        ViewportTargetSpec same = ViewportTargetSpec.relativeScale(120000);
        ViewportTargetSpec different = ViewportTargetSpec.relativeScale(121000);

        assertEquals(first, first);
        assertEquals(first, same);
        assertEquals(first.hashCode(), same.hashCode());
        assertFalse(first.equals(different));
        assertFalse(first.equals(null));
        assertEquals(120000, first.activeValue());
        assertEquals("relative_scale:120000", first.toString());
        assertEquals("absolute_dp:900", ViewportTargetSpec.absoluteDp(900).toString());
    }
}
