package com.shomer.authenticator;

import android.graphics.Bitmap;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.LuminanceSource;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.Result;
import com.google.zxing.common.GlobalHistogramBinarizer;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;

public final class QrDecoder {
    private QrDecoder() {}

    public static String decode(Bitmap bmp) {
        if (bmp == null) return null;
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        if(w<=0||h<=0||(long)w*h>5_000_000L)return null;
        int[] pixels = new int[w * h];
        bmp.getPixels(pixels, 0, w, 0, 0, w, h);

        return decodePixels(w,h,pixels);
    }
    static String decodePixels(int w,int h,int[] pixels) {
        if(w<=0||h<=0||(long)w*h>5_000_000L||pixels==null||pixels.length!=(long)w*h)return null;
        Map<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
        hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
        hints.put(DecodeHintType.POSSIBLE_FORMATS, EnumSet.of(BarcodeFormat.QR_CODE));
        hints.put(DecodeHintType.CHARACTER_SET, "UTF-8");

        LuminanceSource base = new RGBLuminanceSource(w, h, pixels);
        LuminanceSource[] sources = { base, base.invert() };

        for (LuminanceSource src : sources) {
            String r = tryDecode(new BinaryBitmap(new HybridBinarizer(src)), hints);
            if (r != null) return r;
            r = tryDecode(new BinaryBitmap(new GlobalHistogramBinarizer(src)), hints);
            if (r != null) return r;
        }
        int[] rotated=new int[pixels.length];
        for(int y=0;y<h;y++)for(int x=0;x<w;x++)rotated[x*h+h-1-y]=pixels[y*w+x];
        LuminanceSource other=new RGBLuminanceSource(h,w,rotated);
        for(LuminanceSource src:new LuminanceSource[]{other,other.invert()}){
            String decoded=tryDecode(new BinaryBitmap(new HybridBinarizer(src)),hints);if(decoded!=null)return decoded;
        }return null;
    }

    static String decodeLuminance(int w,int h,byte[] gray){
        if(w<1||h<1||(long)w*h>2_000_000L||gray.length!=(long)w*h)return null;
        Map<DecodeHintType,Object> hints=new EnumMap<>(DecodeHintType.class);hints.put(DecodeHintType.TRY_HARDER,Boolean.TRUE);
        LuminanceSource base=new com.google.zxing.PlanarYUVLuminanceSource(gray,w,h,0,0,w,h,false);
        for(LuminanceSource src:new LuminanceSource[]{base,base.invert()}){String decoded=tryDecode(new BinaryBitmap(new HybridBinarizer(src)),hints);if(decoded!=null)return decoded;}return null;
    }

    private static String tryDecode(BinaryBitmap bb, Map<DecodeHintType, Object> hints) {
        try {
            Result r = new QRCodeReader().decode(bb, hints);
            return r != null ? r.getText() : null;
        } catch (Exception ignored) {
            return null;
        }
    }
}
