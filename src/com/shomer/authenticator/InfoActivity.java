package com.shomer.authenticator;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.KeyEvent;
import android.widget.ScrollView;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import com.shomer.authenticator.dpad.Dpad;
import com.shomer.authenticator.dpad.SoftKeys;

public class InfoActivity extends ThemedActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_info);
        SoftKeys.label(this, R.string.soft_back, R.string.soft_select, 0);
        SoftKeys.exposeBackLabel(this);

        ((TextView) findViewById(R.id.version_text))
            .setText("v" + App.versionName(this));

        findViewById(R.id.btn_back).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });

        ((Button) findViewById(R.id.btn_github)).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                openUrl(getString(R.string.info_github_url));
            }
        });
        ((Button) findViewById(R.id.btn_repo)).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                openUrl(getString(R.string.info_repo_url));
            }
        });
    }

    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            Toast.makeText(this, R.string.info_link_unavailable, Toast.LENGTH_SHORT).show();
        }
    }

    private final SoftKeys.BackPress backPress = new SoftKeys.BackPress();

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus) backPress.clear();
    }

    // Up/Down step the page: next item if it is close, else a fixed scroll.
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (backPress.handle(event, hasWindowFocus() && !isFinishing(), this::finish)) return true;
        if (Dpad.stepScroll((ScrollView) findViewById(R.id.page_scroll), event)) return true;
        return super.dispatchKeyEvent(event);
    }
}
