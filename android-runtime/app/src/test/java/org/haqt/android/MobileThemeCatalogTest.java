package org.haqt.android;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Robolectric;
import org.json.JSONObject;
import org.robolectric.annotation.Config;
import java.nio.file.*;
import java.util.*;
import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,manifest=Config.NONE)
public class MobileThemeCatalogTest {
    @Test public void bundledCatalogAndLegacySelection() throws Exception {
        Class<?> c=Class.forName("org.haqt.android.MobileThemes");
        String json=Files.readString(Path.of("src/main/assets/haqt-theme-presets.json"));
        Object catalog=c.getDeclaredMethod("parse",String.class).invoke(null,json);
        java.lang.reflect.Method resolve=c.getDeclaredMethod("resolve",String.class,int.class,boolean.class,String.class);
        assertEquals("crimson-glass",resolve.invoke(catalog,"",-1,true,"crimson-glass"));
        assertEquals("imported",resolve.invoke(catalog,"",4,true,"crimson-glass"));
        assertEquals("dark",resolve.invoke(catalog,"",2,true,"crimson-glass"));
        assertEquals("system",resolve.invoke(catalog,"",4,false,""));
        assertEquals("lcars-console",resolve.invoke(catalog,"lcars-console",4,true,"crimson-glass"));
        assertEquals("imported",resolve.invoke(catalog,"unknown",-1,true,"unknown"));
        List<?> all=(List<?>)c.getDeclaredMethod("all").invoke(catalog);
        assertTrue(all.size()>=72);
    }

    private java.lang.reflect.Field field(String name)throws Exception{
        java.lang.reflect.Field f=MainActivity.class.getDeclaredField(name);f.setAccessible(true);return f;
    }
    @Test public void switchingAppearanceKeepsLiveActivityStateAndPersists()throws Exception{
        MainActivity a=Robolectric.buildActivity(MainActivity.class).create().get();
        try{
            MobileThemes catalog=MobileThemes.parse(Files.readString(Path.of("src/main/assets/haqt-theme-presets.json")));
            field("themes").set(a,catalog);
            field("manifest").set(a,new JSONObject("{\"app\":{\"default_mobile_theme\":\"crimson-glass\"},\"appearance\":{\"background\":\"#101020\"}}"));
            SecureStore store=new SecureStore(a);store.settings.edit().remove("appearance_preset").remove("appearance").commit();
            java.lang.reflect.Method selected=MainActivity.class.getDeclaredMethod("themeId");selected.setAccessible(true);
            java.lang.reflect.Method choose=MainActivity.class.getDeclaredMethod("chooseMobileAppearance",String.class);choose.setAccessible(true);
            assertEquals("crimson-glass",selected.invoke(a));
            field("maFilter").set(a,"existing search");field("maBigNowPlaying").set(a,true);
            choose.invoke(a,"cherry-blossom");
            assertEquals("cherry-blossom",selected.invoke(a));
            assertEquals(catalog.get("cherry-blossom").page,field("page").getInt(a));
            assertEquals("existing search",field("maFilter").get(a));
            assertTrue(field("maBigNowPlaying").getBoolean(a));
            assertFalse(a.isFinishing());assertFalse(a.isDestroyed());
            assertEquals("cherry-blossom",new SecureStore(a).settings.getString("appearance_preset",""));
            choose.invoke(a,"imported");assertEquals("imported",selected.invoke(a));
            assertEquals(android.graphics.Color.parseColor("#101020"),field("page").getInt(a));
        }finally{a.finish();}
    }
}
