package com.builder.htmlapp;

import android.graphics.Rect;
import android.os.Build;
import android.view.accessibility.AccessibilityNodeInfo;

import com.builder.htmlapp.engine.DslNode;

/**
 * DslNode over a live AccessibilityNodeInfo, so ScreenDsl can render the real screen.
 * Bounds are captured once at construction; everything else reads the live node.
 */
public final class A11yDslNode implements DslNode {
    private final AccessibilityNodeInfo node;
    private final Rect bounds = new Rect();

    public A11yDslNode(AccessibilityNodeInfo n) {
        node = n;
        n.getBoundsInScreen(bounds);
    }

    /** The wrapped node, for tap(index) after a render. */
    public AccessibilityNodeInfo node() { return node; }

    /** True when this field sits inside a custom web/surface container. */
    public boolean hasSensitiveSurfaceAncestor() {
        AccessibilityNodeInfo parent = null;
        try { parent = node.getParent(); } catch (Throwable ignored) { return false; }
        while (parent != null) {
            AccessibilityNodeInfo current = parent;
            AccessibilityNodeInfo next = null;
            boolean surface = false;
            try {
                CharSequence raw = current.getClassName();
                String type = raw == null ? "" : raw.toString();
                surface = type.contains("WebView") || type.contains("SurfaceView") || type.contains("TextureView");
                next = current.getParent();
            } catch (Throwable ignored) {
                if (next != null) try { next.recycle(); } catch (Throwable ignoredAgain) { }
                return false;
            } finally {
                try { current.recycle(); } catch (Throwable ignored) { }
            }
            if (surface) {
                if (next != null) try { next.recycle(); } catch (Throwable ignored) { }
                return true;
            }
            parent = next;
        }
        return false;
    }

    @Override public String getPackageName() { CharSequence v = node.getPackageName(); return v == null ? null : v.toString(); }
    @Override public String getClassName() { CharSequence v = node.getClassName(); return v == null ? null : v.toString(); }
    @Override public String getText() { CharSequence v = node.getText(); return v == null ? null : v.toString(); }
    @Override public String getContentDescription() { CharSequence v = node.getContentDescription(); return v == null ? null : v.toString(); }
    @Override public String getHint() {
        if (Build.VERSION.SDK_INT < 26) return null;
        CharSequence v = node.getHintText();
        return v == null ? null : v.toString();
    }
    @Override public boolean isPassword() { return node.isPassword(); }
    @Override public boolean isVisible() { return node.isVisibleToUser(); }
    @Override public boolean getClickable() { return node.isClickable(); }
    @Override public boolean getEditable() { return node.isEditable(); }
    @Override public boolean getScrollable() { return node.isScrollable(); }
    @Override public boolean getChecked() { return node.isChecked(); }
    @Override public boolean getEnabled() { return node.isEnabled(); }
    @Override public int getLeft() { return bounds.left; }
    @Override public int getTop() { return bounds.top; }
    @Override public int getRight() { return bounds.right; }
    @Override public int getBottom() { return bounds.bottom; }
    @Override public int getChildCount() { return node.getChildCount(); }
    @Override public DslNode child(int index) {
        AccessibilityNodeInfo c = node.getChild(index);
        return c == null ? null : new A11yDslNode(c);
    }
}
