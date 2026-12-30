package com.shomer.authenticator;
import android.app.Activity;import android.content.Context;import android.content.res.Configuration;import android.os.Bundle;import android.os.Build;import android.view.View;
/** Actual Android night/light resource selection, independent of system when explicitly chosen. */
public abstract class ThemedActivity extends Activity{
    static final String[] MODES={"Follow system","Shomer Light","Shomer Dark"};
    private int applied;
    static int mode(Context c){return c.getSharedPreferences("appearance",0).getInt("mode",0);}
    static void setMode(Context c,int mode){if(mode>=0&&mode<3)c.getSharedPreferences("appearance",0).edit().putInt("mode",mode).apply();}
    @Override protected void attachBaseContext(Context base){
        applied=mode(base);
        if(applied!=0){Configuration cfg=new Configuration(base.getResources().getConfiguration());cfg.uiMode=(cfg.uiMode&~Configuration.UI_MODE_NIGHT_MASK)|(applied==2?Configuration.UI_MODE_NIGHT_YES:Configuration.UI_MODE_NIGHT_NO);super.attachBaseContext(base.createConfigurationContext(cfg));}
        else super.attachBaseContext(base);
    }
    @Override protected void onCreate(Bundle b){
        super.onCreate(b);
        boolean dark=(getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;
        getWindow().setStatusBarColor(getColor(R.color.bg_header));getWindow().setNavigationBarColor(getColor(R.color.bg_header));
        int ui=getWindow().getDecorView().getSystemUiVisibility();
        ui=dark?ui&~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR:ui|View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        if(Build.VERSION.SDK_INT>=26)ui=dark?ui&~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR:ui|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        getWindow().getDecorView().setSystemUiVisibility(ui);
    }
    @Override protected void onResume(){super.onResume();if(applied!=mode(this))recreate();}
}
