package com.shomer.authenticator;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.widget.ScrollView;
import android.provider.MediaStore;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.shomer.authenticator.dpad.Dpad;
import com.shomer.authenticator.dpad.SoftKeys;

public class AddActivity extends ThemedActivity {

    private static final int REQ_CAMERA      = 201;
    private static final int REQ_PICK_IMAGE  = 202;
    private static final int REQ_PERM_CAMERA = 301;

    private static final String STATE_CAMERA_FILE = "pendingCameraFile";
    private static final String STATE_MANUAL_FORM_VISIBLE = "manualFormVisible";

    private View manualForm;
    private final SoftKeys.BackPress leftPress = new SoftKeys.BackPress();
    private final AccountPress<View> savePress = new AccountPress<>();
    private Uri pendingPhotoUri;
    private File pendingPhoto;
    private AlertDialog replaceSeedDialog;
    private final ExecutorService qrWorker = Executors.newSingleThreadExecutor();
    private Object qrOwner;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_add);
        SoftKeys.label(this, R.string.soft_back, R.string.soft_select, 0);

        manualForm = findViewById(R.id.manual_form);
        if (savedInstanceState != null) {
            if (savedInstanceState.getBoolean(STATE_MANUAL_FORM_VISIBLE)) showManualForm();
            String cameraFile = savedInstanceState.getString(STATE_CAMERA_FILE);
            if (cameraFile != null && cameraFile.matches("auth-qr--?[0-9]+\\.jpg")) {
                File photo = new File(getCacheDir(), cameraFile);
                if (photo.isFile()) {
                    pendingPhoto = photo;
                    pendingPhotoUri = SharedFileProvider.getUriForFile(this, photo);
                }
            }
        }

        findViewById(R.id.btn_back).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });

        findViewById(R.id.card_manual).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                showManualForm();
                EditText n = findViewById(R.id.edit_name);
                n.requestFocus();
            }
        });

        findViewById(R.id.card_camera).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { launchCamera(); }
        });

        findViewById(R.id.card_picture).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { launchPicker(); }
        });

        ((Button) findViewById(R.id.btn_save)).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { saveManual(); }
        });

        ((EditText) findViewById(R.id.edit_name)).setOnEditorActionListener(this::handleManualEditorAction);
        ((EditText) findViewById(R.id.edit_seed)).setOnEditorActionListener(this::handleManualEditorAction);
    }

    // A named software-keyboard action should navigate the form, not write an account.
    boolean handleManualEditorAction(TextView editor, int action, KeyEvent event) {
        if (event != null) return false;
        boolean next = editor == findViewById(R.id.edit_name) && action == EditorInfo.IME_ACTION_NEXT;
        boolean done = editor == findViewById(R.id.edit_seed) && action == EditorInfo.IME_ACTION_DONE;
        if (!next && !done) return false;
        if (isFinishing() || !hasWindowFocus() || !manualForm.isShown()
                || !editor.isShown() || !editor.hasFocus()) return true;
        if (next) findViewById(R.id.edit_seed).requestFocus();
        else findViewById(R.id.btn_save).requestFocusFromTouch();
        return true;
    }

    private void showManualForm() {
        manualForm.setVisibility(View.VISIBLE);
        SoftKeys.label(this, R.string.soft_back, R.string.soft_select, R.string.soft_save);
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean(STATE_MANUAL_FORM_VISIBLE, manualForm.getVisibility() == View.VISIBLE);
        if (pendingPhoto != null) state.putString(STATE_CAMERA_FILE, pendingPhoto.getName());
    }

    // ── Camera ────────────────────────────────────────────────────────────
    private void launchCamera() {
        if (pendingPhoto != null || qrOwner != null) return;
        if (Build.VERSION.SDK_INT >= 23 &&
            checkSelfPermission(Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{ Manifest.permission.CAMERA }, REQ_PERM_CAMERA);
            return;
        }
        boolean beganLaunch = false;
        try {
            // The provider opens only existing files. Allocate a unique output
            // in private cache before handing the specific URI to the camera.
            pendingPhoto = File.createTempFile("auth-qr-", ".jpg", getCacheDir());
            pendingPhotoUri = SharedFileProvider.getUriForFile(this, pendingPhoto);
            Intent i = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            i.putExtra(MediaStore.EXTRA_OUTPUT, pendingPhotoUri);
            i.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            App.beginSubIntent();
            beganLaunch = true;
            startActivityForResult(i, REQ_CAMERA);
        } catch (Exception e) {
            if (beganLaunch) App.endSubIntent();
            clearCameraPhoto();
            Toast.makeText(this, R.string.add_camera_unavailable,
                Toast.LENGTH_LONG).show();
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        if (code == REQ_PERM_CAMERA) {
            if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED)
                launchCamera();
            else
                Toast.makeText(this, "Camera permission denied", Toast.LENGTH_SHORT).show();
        }
    }

    private void launchPicker() {
        if (qrOwner != null) return;
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("image/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        App.beginSubIntent();
        try {
            startActivityForResult(i, REQ_PICK_IMAGE);
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            App.endSubIntent(); // no external activity started, so there will be no result
            Toast.makeText(this, R.string.add_picture_unavailable, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_CAMERA && req != REQ_PICK_IMAGE) return;
        App.endSubIntent();
        if (res != RESULT_OK) {
            if (req == REQ_CAMERA) clearCameraPhoto();
            return;
        }

        final Uri imageUri = req == REQ_CAMERA ? pendingPhotoUri : data == null ? null : data.getData();
        // Transfer ownership of this particular camera file to its decode task.
        // A later activity or camera result must never clean up that task's file.
        final File cameraPhoto = req == REQ_CAMERA ? takeCameraPhoto() : null;
        if (imageUri == null || qrOwner != null) {
            if (cameraPhoto != null) cameraPhoto.delete();
            if (imageUri == null) Toast.makeText(this, "Could not load image", Toast.LENGTH_SHORT).show();
            return;
        }

        final Object owner = new Object();
        qrOwner = owner;
        final Context app = getApplicationContext();
        final Handler main = new Handler(Looper.getMainLooper());
        final WeakReference<AddActivity> activity = new WeakReference<>(this);
        Toast.makeText(this, "Reading QR image…", Toast.LENGTH_SHORT).show();
        qrWorker.execute(() -> {
            String decoded = null;
            boolean readError = false;
            Bitmap bitmap = null;
            try {
                bitmap = decodeSubsampled(app, imageUri, 1280);
                if (bitmap == null) readError = true;
                else decoded = QrDecoder.decode(bitmap);
            } catch (Exception | OutOfMemoryError e) {
                readError = true;
            } finally {
                if (bitmap != null) bitmap.recycle();
                if (cameraPhoto != null) cameraPhoto.delete();
            }
            final String text = decoded;
            final boolean failed = readError;
            main.post(() -> {
                AddActivity target = activity.get();
                if (target != null) target.finishQrDecode(owner, text, failed);
            });
        });
    }

    private void finishQrDecode(Object owner, String text, boolean failed) {
        if (qrOwner != owner) return;
        qrOwner = null;
        if (isFinishing() || isDestroyed()) return;
        if (failed) {
            Toast.makeText(this, R.string.add_image_read_failed, Toast.LENGTH_LONG).show();
            return;
        }
        if (text == null) {
            Toast.makeText(this, "No QR code found in image", Toast.LENGTH_LONG).show();
            return;
        }

        final TotpEntry parsed = OtpAuthUri.parse(text);
        if (parsed == null) {
            // Maybe the QR is just a Base32 secret — prefill manual form
            if (Base32.isValid(text)) {
                offerScannedSeed(text);
            } else {
                Toast.makeText(this, R.string.import_invalid_qr,
                        Toast.LENGTH_LONG).show();
            }
            return;
        }

        OtpImportDialog.show(this, parsed, new Runnable() {
            @Override public void run() { addAndFinish(parsed); }
        });
    }

    private void offerScannedSeed(String scanned) {
        EditText seed = findViewById(R.id.edit_seed);
        String current = seed.getText().toString();
        if (current.trim().isEmpty() || current.equals(scanned)) {
            fillScannedSeed(scanned);
            return;
        }
        if (replaceSeedDialog != null || isFinishing()) return;
        AlertDialog dialog = SoftKeys.wire(new AlertDialog.Builder(this)
                .setTitle(R.string.add_replace_seed_title)
                .setMessage(R.string.add_replace_seed_message)
                .setNegativeButton(R.string.btn_cancel, null)
                .setPositiveButton(R.string.add_replace_seed_action, (ignored, which) -> {
                    // If the draft changed while awaiting an answer, leave it alone.
                    if (current.contentEquals(seed.getText())) fillScannedSeed(scanned);
                })
                .show());
        replaceSeedDialog = dialog;
        dialog.setOnDismissListener(ignored -> {
            if (replaceSeedDialog == dialog) replaceSeedDialog = null;
        });
    }

    private void fillScannedSeed(String scanned) {
        showManualForm();
        ((EditText) findViewById(R.id.edit_seed)).setText(scanned);
        findViewById(R.id.edit_name).requestFocus();
        Toast.makeText(this, R.string.add_raw_seed_review, Toast.LENGTH_LONG).show();
    }

    private void clearCameraPhoto() {
        File photo = takeCameraPhoto();
        if (photo != null) photo.delete();
    }

    private File takeCameraPhoto() {
        if (pendingPhotoUri != null) {
            try {
                revokeUriPermission(pendingPhotoUri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            } catch (SecurityException ignored) {
                // A disconnected camera/provider must not prevent local cleanup.
            } finally {
                pendingPhotoUri = null;
            }
        }
        final File photo = pendingPhoto;
        pendingPhoto = null;
        return photo;
    }

    @Override protected void onDestroy() {
        qrOwner = null;
        // Let an active task close its stream and remove its own cache file.
        qrWorker.shutdown();
        if (isFinishing()) clearCameraPhoto();
        super.onDestroy();
    }

    private static Bitmap decodeSubsampled(Context context, Uri uri, int targetMaxEdge) throws Exception {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        InputStream in = context.getContentResolver().openInputStream(uri);
        try {
            BitmapFactory.decodeStream(in, null, bounds);
        } finally {
            if (in != null) in.close();
        }
        int maxEdge = Math.max(bounds.outWidth, bounds.outHeight);
        int sample = 1;
        while (maxEdge > 0 && (maxEdge / sample) > targetMaxEdge) sample *= 2;

        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        InputStream in2 = context.getContentResolver().openInputStream(uri);
        try {
            return BitmapFactory.decodeStream(in2, null, opts);
        } finally {
            if (in2 != null) in2.close();
        }
    }

    private void saveManual() {
        EditText nameField = findViewById(R.id.edit_name);
        EditText seedField = findViewById(R.id.edit_seed);
        String name = nameField.getText().toString().trim();
        String seed = seedField.getText().toString().trim();
        if (name.isEmpty()) {
            nameField.requestFocus();
            Toast.makeText(this, "Enter a name", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!Base32.hasCompleteManualByte(seed)) {
            seedField.requestFocus();
            Toast.makeText(this, "Invalid Base32 seed", Toast.LENGTH_SHORT).show();
            return;
        }
        addAndFinish(new TotpEntry(name, seed));
    }

    private void addAndFinish(TotpEntry e) {
        try {
            List<TotpEntry> list = EntryStore.load(this);
            list.add(e);
            EntryStore.save(this, list);
            Toast.makeText(this, "Added: " + e.name, Toast.LENGTH_SHORT).show();
            finish();
        } catch (Exception ex) {
            Toast.makeText(this, "Could not save the account.", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (!focused) {
            leftPress.clear();
            savePress.reset();
        }
    }

    @Override
    protected void onPause() {
        leftPress.clear();
        savePress.reset();
        if (replaceSeedDialog != null) replaceSeedDialog.dismiss();
        super.onPause();
    }

    // Up/Down step the page: next item if it is close, else a fixed scroll.
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int key = event.getKeyCode();
        if (SoftKeys.isRight(key)) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) leftPress.clear();
            View target = hasWindowFocus() && manualForm.isShown() ? manualForm : null;
            int device = event.getDeviceId(), scan = event.getScanCode(), source = event.getSource();
            long down = event.getDownTime();
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                savePress.arm(target, key, device, scan, source, down, event.isCanceled());
            } else if (event.getAction() == KeyEvent.ACTION_UP) {
                if (savePress.release(target, key, device, scan, source, down, event.isCanceled())) {
                    saveManual();
                }
                savePress.reset();
            }
            return true;
        }
        if (event.getAction() == KeyEvent.ACTION_DOWN) savePress.reset();
        if (leftPress.handle(event, hasWindowFocus() && !isFinishing(), this::finish)) return true;
        if (Dpad.stepScroll((ScrollView) findViewById(R.id.page_scroll), event)) return true;
        return super.dispatchKeyEvent(event);
    }
}
