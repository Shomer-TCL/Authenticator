package com.shomer.authenticator;
import java.nio.ByteBuffer;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
/** Per-account RFC 4226+6238; defaults retain legacy behavior. */
public final class TotpGenerator {
    static final int PERIOD=30,DIGITS=6;
    static final String ALGORITHM="SHA1";
    private TotpGenerator(){}
    public static String code(String seed){return code(new TotpEntry("",seed));}
    public static String code(TotpEntry e){return codeAt(e,System.currentTimeMillis());}
    static String codeAt(String seed,long now){return codeAt(new TotpEntry("",seed),now);}
    static String codeAt(TotpEntry e,long now){
        try {
            if(!e.supportedParameters())return "------";
            byte[] k=Base32.decode(e.seed);
            if(k.length==0)return unavailable(e.digits);
            long count=e.isHotp()?e.counter:now/1000/e.period;
            if(count<0)return unavailable(e.digits);
            Mac mac=Mac.getInstance("Hmac"+e.algorithm);
            mac.init(new SecretKeySpec(k,"Hmac"+e.algorithm));
            java.util.Arrays.fill(k,(byte)0);
            byte[] h=mac.doFinal(ByteBuffer.allocate(8).putLong(count).array());
            int i=h[h.length-1]&15,b=(h[i]&127)<<24|(h[i+1]&255)<<16|(h[i+2]&255)<<8|(h[i+3]&255);
            int m=1;for(int n=0;n<e.digits;n++)m*=10;
            String s=Integer.toString(b%m);while(s.length()<e.digits)s="0"+s;return s;
        }catch(Exception bad){return unavailable(e.digits);}
    }
    private static String unavailable(int n){return n==7?"-------":n==8?"--------":"------";}
    static boolean isGeneratedCode(String s){return s!=null&&s.matches("[0-9]{6,8}");}
    static String format(String c){return isGeneratedCode(c)?c.substring(0,c.length()/2)+" "+c.substring(c.length()/2):c;}
    static int secondsRemainingAt(TotpEntry e,long now){int p=e.period>0&&e.period<=86400?e.period:30;return p-(int)((now/1000%p+p)%p);}
    static int secondsRemainingAt(long now){return secondsRemainingAt(new TotpEntry("",""),now);}
    public static int secondsRemaining(){return secondsRemainingAt(System.currentTimeMillis());}
    public static int period(){return PERIOD;}
}
