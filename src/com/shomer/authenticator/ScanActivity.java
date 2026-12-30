package com.shomer.authenticator;
import android.app.Activity;import android.content.pm.PackageManager;import android.graphics.ImageFormat;
import android.hardware.Camera;import android.os.*;import android.view.*;import android.widget.TextView;
import java.util.concurrent.*;import com.shomer.authenticator.dpad.SoftKeys;
/** Local live QR scanner. No saved photos. Explicit Photo fallback for incompatible cameras. */
@SuppressWarnings("deprecation")
public final class ScanActivity extends ThemedActivity implements SurfaceHolder.Callback{
    static final int PHOTO=Activity.RESULT_FIRST_USER;
    private static String pending;
    static String consume(){String s=pending;pending=null;return s;}
    private SurfaceView preview;private TextView status;private Camera camera;
    private boolean resumed,surfaceReady,scanning;private int generation,width,height;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final SoftKeys.BackPress left=new SoftKeys.BackPress();
    private final AccountPress<ScanActivity> right=new AccountPress<>();
    @Override protected void onCreate(Bundle b){
        super.onCreate(b);pending=null;setContentView(R.layout.activity_scan);
        status=findViewById(R.id.scan_status);preview=findViewById(R.id.camera_preview);
        SoftKeys.label(this,R.string.soft_back,R.string.dialog_ok_hint,R.string.scan_photo);preview.getHolder().addCallback(this);
        SoftKeys.exposeAction(this,R.id.soft_left,this::finish);SoftKeys.exposeAction(this,R.id.soft_right,this::fallback);
        findViewById(R.id.soft_left).requestFocus();
    }
    private void fallback(){setResult(PHOTO);finish();}
    @Override protected void onResume(){super.onResume();resumed=true;if(surfaceReady)startCamera();}
    @Override protected void onPause(){resumed=false;stopCamera();super.onPause();}
    @Override protected void onDestroy(){stopCamera();worker.shutdown();super.onDestroy();}
    @Override public void surfaceCreated(SurfaceHolder h){surfaceReady=true;if(resumed)startCamera();}
    @Override public void surfaceChanged(SurfaceHolder h,int f,int w,int ht){if(resumed&&camera==null)startCamera();}
    @Override public void surfaceDestroyed(SurfaceHolder h){surfaceReady=false;stopCamera();}
    private void startCamera(){
        if(!resumed||camera!=null||isFinishing())return;
        if(checkSelfPermission(android.Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){status.setText("Camera permission required. Back to retry.");return;}
        try{
            Camera.CameraInfo info=new Camera.CameraInfo();int selected=-1;
            for(int i=0;i<Camera.getNumberOfCameras();i++){Camera.getCameraInfo(i,info);if(info.facing==Camera.CameraInfo.CAMERA_FACING_BACK){selected=i;break;}}
            if(selected<0&&Camera.getNumberOfCameras()>0)selected=0;if(selected<0)throw new IllegalStateException();
            Camera.getCameraInfo(selected,info);camera=Camera.open(selected);Camera.Parameters p=camera.getParameters();Camera.Size best=null;
            for(Camera.Size s:p.getSupportedPreviewSizes())if((long)s.width*s.height<=1280L*960&&(best==null||s.width*s.height>best.width*best.height))best=s;
            if(best!=null)p.setPreviewSize(best.width,best.height);
            java.util.List<String> modes=p.getSupportedFocusModes();
            if(modes!=null&&modes.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE))p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
            if(p.getSupportedPreviewFormats().contains(ImageFormat.NV21))p.setPreviewFormat(ImageFormat.NV21);
            camera.setParameters(p);Camera.Parameters current=camera.getParameters();width=current.getPreviewSize().width;height=current.getPreviewSize().height;
            if(current.getPreviewFormat()!=ImageFormat.NV21||(long)width*height>2_000_000L)throw new IllegalStateException();
            int degrees=getWindowManager().getDefaultDisplay().getRotation()*90;
            camera.setDisplayOrientation((info.facing==Camera.CameraInfo.CAMERA_FACING_FRONT?360-(info.orientation+degrees)%360:info.orientation-degrees+360)%360);
            camera.setPreviewDisplay(preview.getHolder());camera.startPreview();status.setText("Hold QR in view. Scanning automatically…");nextFrame();
        }catch(Exception bad){stopCamera();status.setText("Live camera unavailable. Press Photo to use the camera app.");}
    }
    private void nextFrame(){
        if(!resumed||camera==null||scanning||isFinishing())return;
        int owner=generation,w=width,h=height;
        try{camera.setOneShotPreviewCallback((data,source)->{
            if(owner!=generation||camera!=source||!resumed||scanning||data==null||data.length<(long)w*h)return;
            scanning=true;byte[] gray=java.util.Arrays.copyOf(data,w*h);
            worker.execute(()->{
                String value=null;try{value=QrDecoder.decodeLuminance(w,h,gray);}catch(RuntimeException ignored){}finally{java.util.Arrays.fill(gray,(byte)0);}
                String decoded=value;main.post(()->{if(owner!=generation||!resumed||isFinishing())return;scanning=false;
                    if(decoded!=null){pending=decoded;setResult(RESULT_OK);finish();}else main.postDelayed(this::nextFrame,350);});
            });
        });}catch(RuntimeException bad){stopCamera();status.setText("Camera stopped. Press Photo to retry.");}
    }
    private void stopCamera(){
        generation++;scanning=false;main.removeCallbacksAndMessages(null);left.clear();right.reset();Camera old=camera;camera=null;
        if(old!=null){try{old.setPreviewCallback(null);old.stopPreview();}catch(RuntimeException ignored){}try{old.release();}catch(RuntimeException ignored){}}
    }
    @Override public void onWindowFocusChanged(boolean focused){super.onWindowFocusChanged(focused);if(!focused){left.clear();right.reset();}}
    @Override public boolean dispatchKeyEvent(KeyEvent e){
        if(SoftKeys.isRight(e.getKeyCode())){
            ScanActivity target=hasWindowFocus()&&!isFinishing()?this:null;
            if(e.getAction()==KeyEvent.ACTION_DOWN&&e.getRepeatCount()==0)right.arm(target,e.getKeyCode(),e.getDeviceId(),e.getScanCode(),e.getSource(),e.getDownTime(),e.isCanceled());
            else if(e.getAction()==KeyEvent.ACTION_UP){if(right.release(target,e.getKeyCode(),e.getDeviceId(),e.getScanCode(),e.getSource(),e.getDownTime(),e.isCanceled()))fallback();right.reset();}
            return true;
        }
        if(e.getAction()==KeyEvent.ACTION_DOWN)right.reset();
        if(left.handle(e,hasWindowFocus()&&!isFinishing(),this::finish))return true;
        return super.dispatchKeyEvent(e);
    }
}
