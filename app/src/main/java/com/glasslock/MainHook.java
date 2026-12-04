package com.glasslock;

import android.view.View;
import android.view.ViewGroup;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class MainHook implements IXposedHookLoadPackage {

    // Classes that represent the PIN bouncer (AOSP names + Samsung variants).
    private static final String[] PIN_CLASSES = {
            "com.android.keyguard.KeyguardPinBasedInputView",
            "com.android.keyguard.KeyguardPINView",
            "com.android.keyguard.KeyguardSecPinView",
    };
    // Alphanumeric password bouncer.
    private static final String[] PASSWORD_CLASSES = {
            "com.android.keyguard.KeyguardPasswordView",
            "com.android.keyguard.KeyguardSecPasswordView",
    };

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpp) {
        if (!"com.android.systemui".equals(lpp.packageName)) return;

        int hooked = 0;
        for (String name : PIN_CLASSES) hooked += hook(lpp, name, true);
        for (String name : PASSWORD_CLASSES) hooked += hook(lpp, name, false);
        XposedBridge.log("GlassLock: hooked " + hooked + " keyguard view classes");
    }

    private int hook(XC_LoadPackage.LoadPackageParam lpp, String name, final boolean pin) {
        Class<?> c = XposedHelpers.findClassIfExists(name, lpp.classLoader);
        if (c == null) return 0;
        XposedBridge.hookAllConstructors(c, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                final View v = (View) param.thisObject;
                v.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                    @Override public void onViewAttachedToWindow(View view) {
                        try {
                            if (pin) GlassInstaller.installPin((ViewGroup) view);
                            else GlassInstaller.installPassword((ViewGroup) view);
                        } catch (Throwable t) {
                            XposedBridge.log("GlassLock: install failed: " + t);
                            XposedBridge.log(t);
                        }
                    }
                    @Override public void onViewDetachedFromWindow(View view) { }
                });
            }
        });
        return 1;
    }
}
