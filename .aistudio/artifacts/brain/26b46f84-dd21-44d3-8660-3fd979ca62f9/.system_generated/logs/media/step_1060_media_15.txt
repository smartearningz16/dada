package org.chromium.webapk.shell_apk.h2o;

import android.content.ComponentName;
import android.content.Context;
import defpackage.b;
import defpackage.d;
import defpackage.d0;
import defpackage.e;
import defpackage.g;
import org.chromium.webapk.shell_apk.TransparentLauncherActivity;

/* JADX INFO: compiled from: chromium-WebApk.apk-default-1 */
/* JADX INFO: loaded from: classes.dex */
public class H2OTransparentLauncherActivity extends TransparentLauncherActivity {
    /* JADX WARN: Code duplicated, block: B:19:0x0057  */
    @Override // org.chromium.webapk.shell_apk.TransparentLauncherActivity
    public final void a(e eVar) {
        ComponentName componentName;
        if (eVar != null) {
            d0.b(getApplicationContext(), eVar);
            boolean zB = g.b(eVar);
            Context applicationContext = getApplicationContext();
            boolean z = eVar.a;
            if (zB) {
                boolean z2 = !z;
                int componentEnabledSetting = applicationContext.getPackageManager().getComponentEnabledSetting(new ComponentName(applicationContext, (Class<?>) H2OOpaqueMainActivity.class));
                if (componentEnabledSetting != 0) {
                    z2 = componentEnabledSetting == 1;
                }
                if (z2) {
                    componentName = null;
                } else {
                    componentName = new ComponentName(applicationContext, (Class<?>) H2OMainActivity.class);
                }
            } else {
                int componentEnabledSetting2 = applicationContext.getPackageManager().getComponentEnabledSetting(new ComponentName(applicationContext, (Class<?>) H2OMainActivity.class));
                if (componentEnabledSetting2 != 0) {
                    z = componentEnabledSetting2 == 1;
                }
                if (z) {
                    componentName = null;
                } else {
                    componentName = new ComponentName(applicationContext, (Class<?>) SplashActivity.class);
                }
            }
            if (componentName != null) {
                b.a(getApplicationContext(), getIntent(), eVar.j, -1L, componentName);
            } else if (!zB) {
                d.a(this, eVar, null, 268435456, false);
            } else {
                Context applicationContext2 = getApplicationContext();
                b.a(applicationContext2, getIntent(), eVar.j, eVar.h, new ComponentName(applicationContext2, (Class<?>) SplashActivity.class));
            }
        }
    }
}
