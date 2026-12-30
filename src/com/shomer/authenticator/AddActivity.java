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
    private static final int REQ_SCAN=203;
    private static final int REQ_PICK_IMAGE  = 202;
    private static final int REQ_PERM_CAMERA = 301;

    private static final String STATE_CAMERA_FILE = "pendingCameraFile";
    private static final String STATE_MANUAL_FORM_VISIBLE = "manualFormVisible";

    private View manualForm,methodPanel;
    private TextView parametersLabel,statusLabel;
    private TotpEntry draft=new TotpEntry(),editing;
    private static TotpEntry editPending;
    static void editNext(TotpEntry e){editPending=e.copy();}
    static void clearEdit(){editPending=null;}
    private int pendingRequest;
    private AlertDialog reviewDialog;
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
        SoftKeys.exposeAction(this, R.id.soft_left, this::onBackPressed);
        findViewById(R.id.soft_left).setNextFocusUpId(R.id.btn_import_file);
        SoftKeys.exposeAction(this, R.id.soft_right, () -> {
            if (manualForm != null && manualForm.isShown()) saveManual();
        });

        manualForm=findViewById(R.id.manual_form);
        methodPanel=findViewById(R.id.add_methods);parametersLabel=findViewById(R.id.btn_parameters);statusLabel=findViewById(R.id.add_status);
        updateParameters();
        parametersLabel.setOnClickListener(v->showParameters());
        findViewById(R.id.btn_import_file).setOnClickListener(v->startActivity(new Intent(this,SettingsActivity.class).putExtra("start_import",true)));
        if(editPending!=null){editing=editPending;editPending=null;
            ((TextView)findViewById(R.id.add_header_title)).setText(R.string.edit_account_title);
            fillReview(editing);}
        if(savedInstanceState!=null&&savedInstanceState.getBoolean("was_editing")&&editing==null){
            Toast.makeText(this,"Reopen account to continue editing.",Toast.LENGTH_LONG).show();finish();return;
        }
        if (savedInstanceState != null) {
            pendingRequest=savedInstanceState.getInt("pending_request");
            if(savedInstanceState.getBoolean(STATE_MANUAL_FORM_VISIBLE)){showManualForm();showStatus("Re-enter the secret and parameters to continue.");}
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
            @Override public void onClick(View v) { launchScanner(); }
        });

        findViewById(R.id.card_picture).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { launchPicker(); }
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
        else findViewById(R.id.soft_right).requestFocusFromTouch();
        return true;
    }

    private void showManualForm() {
        manualForm.setVisibility(View.VISIBLE);methodPanel.setVisibility(View.GONE);((ScrollView)findViewById(R.id.page_scroll)).scrollTo(0,0);
        SoftKeys.label(this, R.string.btn_cancel, R.string.soft_select, R.string.soft_save);
        findViewById(R.id.soft_right).setNextFocusUpId(R.id.btn_parameters);
        findViewById(R.id.soft_left).setNextFocusUpId(R.id.btn_parameters);
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt("pending_request",pendingRequest);state.putBoolean("was_editing",editing!=null);
        state.putBoolean(STATE_MANUAL_FORM_VISIBLE, manualForm.getVisibility() == View.VISIBLE);
        if (pendingPhoto != null) state.putString(STATE_CAMERA_FILE, pendingPhoto.getName());
    }

    private void launchScanner(){
        if(pendingRequest!=0||qrOwner!=null||reviewDialog!=null)return;
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{Manifest.permission.CAMERA},REQ_PERM_CAMERA);return;}
        try{ScanActivity.consume();pendingRequest=REQ_SCAN;startActivityForResult(new Intent(this,ScanActivity.class),REQ_SCAN);}
        catch(RuntimeException bad){pendingRequest=0;launchCamera();}
    }
    // ── Camera ────────────────────────────────────────────────────────────
    private void launchCamera() {
        if(pendingRequest!=0||pendingPhoto!=null||qrOwner!=null||reviewDialog!=null)return;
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
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            i.setClipData(android.content.ClipData.newRawUri("QR capture",pendingPhotoUri));
            App.beginSubIntent();
            beganLaunch=true;pendingRequest=REQ_CAMERA;
            startActivityForResult(i,REQ_CAMERA);
        } catch (Exception e) {
            if(beganLaunch)App.endSubIntent();pendingRequest=0;
            clearCameraPhoto();
            Toast.makeText(this, R.string.add_camera_unavailable,
                Toast.LENGTH_LONG).show();
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        if (code == REQ_PERM_CAMERA) {
            if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED)
                launchScanner();
            else
                Toast.makeText(this, "Camera permission denied", Toast.LENGTH_SHORT).show();
        }
    }

    private void launchPicker() {
        if(pendingRequest!=0||qrOwner!=null||reviewDialog!=null)return;
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.setType("image/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        App.beginSubIntent();
        try {
            pendingRequest=REQ_PICK_IMAGE;startActivityForResult(i,REQ_PICK_IMAGE);
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            pendingRequest=0;App.endSubIntent(); // no external activity started, so there will be no result
            Toast.makeText(this, R.string.add_picture_unavailable, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req,res,data);
        if(req==REQ_SCAN&&pendingRequest==req){
            pendingRequest=0;String value=ScanActivity.consume();
            if(res==ScanActivity.PHOTO)launchCamera();else if(res==RESULT_OK&&value!=null){Object owner=new Object();qrOwner=owner;finishQrDecode(owner,value,false);}
            return;
        }
        if((req!=REQ_CAMERA&&req!=REQ_PICK_IMAGE)||pendingRequest!=req)return;
        pendingRequest=0;App.endSubIntent();
        if(res!=RESULT_OK){if(req==REQ_CAMERA)clearCameraPhoto();showStatus("Canceled. You can try again.");return;}
        Uri returned=data==null?null:data.getData();
        Bitmap preview=null;
        if(req==REQ_CAMERA&&data!=null&&data.getExtras()!=null){
            Object thumb=data.getExtras().get("data");if(thumb instanceof Bitmap)preview=(Bitmap)thumb;
        }
        final Uri imageUri=req==REQ_CAMERA&&pendingPhoto!=null&&pendingPhoto.length()>0?pendingPhotoUri:returned;
        final File cameraPhoto=req==REQ_CAMERA?takeCameraPhoto():null;
        final Bitmap cameraPreview=preview;
        if((imageUri==null&&cameraPreview==null)||qrOwner!=null){
            if(cameraPhoto!=null)cameraPhoto.delete();if(cameraPreview!=null)cameraPreview.recycle();
            showStatus("Camera returned no image. Retry or use a saved QR image.");return;
        }
        final Object owner = new Object();
        qrOwner = owner;
        final Context app = getApplicationContext();
        final Handler main = new Handler(Looper.getMainLooper());
        final WeakReference<AddActivity> activity = new WeakReference<>(this);
        showStatus("Reading QR image…");
        qrWorker.execute(() -> {
            String decoded = null;
            boolean readError = false;
            Bitmap bitmap = null;
            try {
                if(imageUri!=null){
                    try{
                        bitmap=decodeSubsampled(app,imageUri,1280);
                        if(bitmap!=null)decoded=QrDecoder.decode(bitmap);
                        if(decoded==null){if(bitmap!=null){bitmap.recycle();bitmap=null;}bitmap=decodeSubsampled(app,imageUri,2048);if(bitmap!=null)decoded=QrDecoder.decode(bitmap);}
                    }catch(Exception unreadable){if(cameraPreview==null)throw unreadable;}
                }
                if(decoded==null&&cameraPreview!=null)decoded=QrDecoder.decode(cameraPreview);
                readError=bitmap==null&&cameraPreview==null;
            } catch (Exception | OutOfMemoryError e) {
                readError = true;
            } finally {
                if(bitmap!=null)bitmap.recycle();if(cameraPreview!=null)cameraPreview.recycle();
                if(cameraPhoto != null) cameraPhoto.delete();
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
            showStatus(getString(R.string.add_image_read_failed));
            return;
        }
        if (text == null) {
            showStatus("No QR found. Try a clearer, larger image.");
            return;
        }

        if(text.trim().toLowerCase(java.util.Locale.ROOT).startsWith("otpauth-migration://")){
            try{reviewDialog=ImportReview.show(this,GoogleMigration.parse(text),this::finish);
                if(reviewDialog!=null)reviewDialog.setOnDismissListener(d->reviewDialog=null);
                else showStatus("No new supported accounts in transfer.");}
            catch(Exception bad){showStatus("Invalid Google transfer QR.");}return;
        }
        TotpEntry parsed=OtpAuthUri.parse(text);
        if(parsed!=null){
            EditText seed=findViewById(R.id.edit_seed);
            if(seed.length()>0){
                reviewDialog=SoftKeys.wire(new AlertDialog.Builder(this).setTitle("Replace unsaved draft?")
                    .setMessage("Use the scanned account instead.").setNegativeButton(R.string.btn_cancel,null)
                    .setPositiveButton("Replace",(d,w)->{fillReview(parsed);showStatus("Review account and parameters, then Save.");}).show());
                reviewDialog.setOnDismissListener(d->reviewDialog=null);
            }else{fillReview(parsed);showStatus("QR read. Check account and parameters, then Save.");}
            return;
        }
        if(Base32.isAccountSecret(text))offerScannedSeed(text);
        else showStatus("Unsupported OTP QR. Use TOTP, HOTP or Google transfer.");
    }

    private void showStatus(String message){statusLabel.setText(message);statusLabel.setVisibility(View.VISIBLE);Toast.makeText(this,message,Toast.LENGTH_LONG).show();}
    private void fillReview(TotpEntry e){
        draft=e.copy();showManualForm();
        ((EditText)findViewById(R.id.edit_name)).setText(e.name);
        ((EditText)findViewById(R.id.edit_seed)).setText(e.seed);
        updateParameters();findViewById(R.id.edit_name).requestFocus();
    }
    private void updateParameters(){parametersLabel.setText(draft.parameters());}
    private void showParameters(){
        android.widget.LinearLayout fields=new android.widget.LinearLayout(this);fields.setOrientation(android.widget.LinearLayout.VERTICAL);
        int pad=(int)(8*getResources().getDisplayMetrics().density);fields.setPadding(pad,pad,pad,pad);
        String[] types={"TOTP","HOTP"},algs={"SHA1","SHA256","SHA512"};
        android.widget.Spinner type=spinner(fields,"Type",types,draft.isHotp()?1:0),alg=spinner(fields,"Algorithm",algs,"SHA256".equals(draft.algorithm)?1:"SHA512".equals(draft.algorithm)?2:0),digits=spinner(fields,"Digits",new String[]{"6","7","8"},draft.digits-6);
        TextView caption=new TextView(this);fields.addView(caption);
        EditText value=new EditText(this);value.setId(View.generateViewId());value.setSingleLine(true);value.setSaveEnabled(false);value.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);fields.addView(value);
        int[] last={type.getSelectedItemPosition()};caption.setText(last[0]==1?"Counter":"Period (seconds)");value.setText(last[0]==1?Long.toString(draft.counter):Integer.toString(draft.period));
        type.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
            public void onNothingSelected(android.widget.AdapterView<?> p){}
            public void onItemSelected(android.widget.AdapterView<?> p,View v,int n,long id){if(n!=last[0]){last[0]=n;caption.setText(n==1?"Counter":"Period (seconds)");value.setText(n==1?Long.toString(draft.counter):Integer.toString(draft.period));}}
        });
        ScrollView scroll=new ScrollView(this);scroll.addView(fields);
        AlertDialog d=SoftKeys.wire(new AlertDialog.Builder(this).setTitle("OTP parameters").setView(scroll).setNegativeButton(R.string.btn_cancel,null).setPositiveButton("Done",null).show());
        value.setNextFocusDownId(android.R.id.button1);
        d.getButton(AlertDialog.BUTTON_POSITIVE).setNextFocusUpId(value.getId());
        type.requestFocus();
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            TotpEntry next=draft.copy();next.type=type.getSelectedItemPosition()==1?"hotp":"totp";next.algorithm=algs[alg.getSelectedItemPosition()];next.digits=digits.getSelectedItemPosition()+6;
            try{if(next.isHotp())next.counter=OtpAuthUri.unsigned(value.getText().toString());else next.period=OtpAuthUri.number(value.getText().toString(),86400);
                if(!next.supportedParameters())throw new IllegalArgumentException();draft=next;updateParameters();d.dismiss();}
            catch(Exception bad){value.setError("Invalid number");value.requestFocus();}
        });
    }
    private android.widget.Spinner spinner(android.widget.LinearLayout fields,String label,String[] options,int selected){
        TextView title=new TextView(this);title.setText(label);fields.addView(title);
        android.widget.Spinner spin=new android.widget.Spinner(this);
        android.widget.ArrayAdapter<String> adapter=new android.widget.ArrayAdapter<>(this,android.R.layout.simple_spinner_item,options);adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spin.setAdapter(adapter);spin.setSelection(Math.max(0,Math.min(options.length-1,selected)));spin.setBackgroundResource(R.drawable.btn_card);spin.setMinimumHeight(40);fields.addView(spin);return spin;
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
        draft=new TotpEntry();updateParameters();showManualForm();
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
                revokeUriPermission(pendingPhotoUri, Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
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
        qrOwner=null;if(reviewDialog!=null)reviewDialog.dismiss();
        EditText seed=findViewById(R.id.edit_seed);if(seed!=null)seed.getText().clear();
        // Let an active task close its stream and remove its own cache file.
        qrWorker.shutdown();
        if(isFinishing()){if(pendingRequest==REQ_CAMERA||pendingRequest==REQ_PICK_IMAGE)App.endSubIntent();pendingRequest=0;clearCameraPhoto();}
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
        if (!Base32.hasCompleteManualByte(seed) || !Base32.isAccountSecret(seed)) {
            seedField.requestFocus();
            Toast.makeText(this, "Invalid Base32 seed", Toast.LENGTH_SHORT).show();
            return;
        }
        if(!OtpAuthUri.safeLabel(name)){nameField.setError("Invalid account name");return;}
        TotpEntry entry=draft.copy();entry.name=name;entry.seed=Base32.normalized(seed);addAndFinish(entry);
    }

    private void addAndFinish(TotpEntry e) {
        try {
            if(editing!=null){if(!EntryStore.replaceIfUnchanged(this,editing,e)){showStatus("Account changed. Reopen it from the list.");return;}}
            else if(EntryStore.appendReviewed(this,java.util.Collections.singletonList(e))==0){showStatus("This account is already present.");return;}
            Toast.makeText(this,editing==null?"Account added":"Account updated",Toast.LENGTH_SHORT).show();
            finish();
        } catch (Exception ex) {
            Toast.makeText(this, "Could not save the account.", Toast.LENGTH_LONG).show();
        }
    }

    @Override public void onBackPressed(){
        if(manualForm.isShown()&&editing==null){manualForm.setVisibility(View.GONE);methodPanel.setVisibility(View.VISIBLE);SoftKeys.label(this,R.string.soft_back,R.string.soft_select,0);findViewById(R.id.soft_left).setNextFocusUpId(R.id.btn_import_file);findViewById(R.id.card_manual).requestFocus();return;}
        super.onBackPressed();
    }
    private boolean firstKeypadFocus = true;
    @Override
    public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused && firstKeypadFocus) {
            firstKeypadFocus = false;
            SoftKeys.hideInitialKeyboard(this);
        }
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
        if (leftPress.handle(event, hasWindowFocus() && !isFinishing(), this::onBackPressed)) return true;
        if (event.getAction() == KeyEvent.ACTION_DOWN && key == KeyEvent.KEYCODE_DPAD_DOWN) {
            View focus = getCurrentFocus();
            if (focus == parametersLabel && manualForm.isShown()
                    && findViewById(R.id.soft_right).requestFocus()) return true;
            if (focus == findViewById(R.id.btn_import_file) && methodPanel.isShown()
                    && findViewById(R.id.soft_left).requestFocus()) return true;
        }
        if (Dpad.stepScroll((ScrollView) findViewById(R.id.page_scroll), event)) return true;
        return super.dispatchKeyEvent(event);
    }
}
