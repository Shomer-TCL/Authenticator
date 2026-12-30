package com.shomer.qa.qrpicker;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.net.Uri;
import android.widget.Button;
import java.io.FileOutputStream;
import java.io.InputStream;

/** Isolated CI-only document chooser. It never accepts another file or real account. */
public final class PickerActivity extends Activity {
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (!Intent.ACTION_OPEN_DOCUMENT.equals(getIntent().getAction())
                || !"image/*".equals(getIntent().getType())
                || !getIntent().hasCategory(Intent.CATEGORY_OPENABLE)) {
            setResult(RESULT_CANCELED); finish(); return;
        }
        Button select = new Button(this);
        select.setText("Select synthetic QR image");
        select.setFocusableInTouchMode(true);
        select.setOnClickListener(view -> {
            try (InputStream in = getAssets().open("SyntheticImageAccount.png");
                 FileOutputStream out = openFileOutput("synthetic.png", MODE_PRIVATE)) {
                byte[] buf = new byte[4096];
                int count;
                while ((count = in.read(buf)) != -1) out.write(buf, 0, count);
            } catch (Exception failure) {
                setResult(RESULT_CANCELED); finish(); return;
            }
            Uri uri = Uri.parse("content://com.shomer.qa.qrpicker.image/synthetic.png");
            Intent result = new Intent().setData(uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            setResult(RESULT_OK, result);
            finish();
        });
        setContentView(select);
        select.requestFocus();
    }
}
