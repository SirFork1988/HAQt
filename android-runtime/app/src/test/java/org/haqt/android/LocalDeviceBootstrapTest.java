package org.haqt.android;

import java.lang.reflect.InvocationTargetException;
import kotlin.coroutines.EmptyCoroutineContext;
import kotlinx.coroutines.Dispatchers;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35, manifest=Config.NONE)
public class LocalDeviceBootstrapTest {
    @Test public void androidMainDispatcherResolves() {
        // This is the exact pre-allocation probe; absent Android dispatcher throws here.
        Dispatchers.getMain().getImmediate().isDispatchNeeded(EmptyCoroutineContext.INSTANCE);
        assertFalse(Dispatchers.getMain().toString().contains("missing"));
    }
    @Test public void diagnosticsContainTypesOnly() {
        Throwable inner=new IllegalStateException("https://example.invalid/raw-private?token=synthetic-secret");
        String code=LocalDeviceDiagnostics.code("startup",new InvocationTargetException(inner));
        assertEquals("startup/InvocationTargetException/IllegalStateException",code);
        assertFalse(code.contains("synthetic-secret"));
        assertFalse(code.contains("example.invalid"));
    }
}
