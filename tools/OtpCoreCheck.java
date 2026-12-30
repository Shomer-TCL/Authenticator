package com.shomer.authenticator;
import java.nio.charset.StandardCharsets;
import java.io.ByteArrayOutputStream;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.common.BitMatrix;
import org.json.JSONObject;
/** Synthetic and published RFC vectors only. Never run using real accounts. */
public final class OtpCoreCheck {
    static int checks;
    static void check(boolean value){checks++;if(!value)throw new AssertionError("Synthetic OTP check "+checks);}
    static String b32(String s){return Base32.encode(s.getBytes(StandardCharsets.US_ASCII));}
    static void bytes(ByteArrayOutputStream out,int tag,byte[] b){out.write(tag);varint(out,b.length);out.write(b,0,b.length);}
    static void varint(ByteArrayOutputStream out,long n){while((n&~127L)!=0){out.write((int)(n&127)|128);n>>>=7;}out.write((int)n);}
    public static void main(String[] args)throws Exception{
        String secret=b32("12345678901234567890");
        TotpEntry t=new TotpEntry("Demo",secret);t.digits=8;
        check("94287082".equals(TotpGenerator.codeAt(t,59000)));
        t.algorithm="SHA256";t.seed=b32("12345678901234567890123456789012");check("46119246".equals(TotpGenerator.codeAt(t,59000)));
        t.algorithm="SHA512";t.seed=b32("1234567890123456789012345678901234567890123456789012345678901234");check("90693936".equals(TotpGenerator.codeAt(t,59000)));
        t.algorithm="SHA1";t.seed=secret;t.type="hotp";t.digits=6;
        String[] expect={"755224","287082","359152","969429","338314","254676","287922","162583","399871","520489"};
        for(int i=0;i<expect.length;i++){t.counter=i;check(expect[i].equals(TotpGenerator.codeAt(t,0)));}
        String url="otpauth://totp/Example%20Co:Guest%2BTest?secret="+secret+"&issuer=Example%20Co&algorithm=SHA256&digits=8&period=60";
        TotpEntry parsed=OtpAuthUri.parse(url);check(parsed!=null&&parsed.issuer.equals("Example Co")&&parsed.name.equals("Example Co (Guest+Test)")&&parsed.digits==8&&parsed.period==60&&parsed.algorithm.equals("SHA256"));
        check(TotpGenerator.secondsRemainingAt(parsed,59000)==1);
        check(OtpAuthUri.parse(url+"&digits=6")==null);
        check(OtpAuthUri.parse(url.replace("SHA256","MD5"))==null);
        check(OtpAuthUri.parse("otpauth://hotp/Demo?secret="+secret)==null);
        TotpEntry hotp=OtpAuthUri.parse("otpauth://hotp/Demo?secret="+secret+"&counter=9");
        check(hotp!=null&&hotp.counter==9&&"520489".equals(TotpGenerator.codeAt(hotp,0)));
        check(!Base32.isAccountSecret("A")&&!Base32.isAccountSecret(secret+"=junk"));
        java.util.List<TotpEntry> original=java.util.Arrays.asList(parsed,hotp);
        java.util.List<TotpEntry> unpack=JsonCodec.parseVault(JsonCodec.serialize(original));
        check(unpack.get(0).sameAccount(parsed)&&unpack.get(1).sameAccount(hotp));
        TotpEntry old=JsonCodec.parseVault("{\"v\":1,\"entries\":[{\"name\":\"Legacy\",\"seed\":\""+secret+"\"}]}").get(0);
        check(old.digits==6&&old.period==30&&old.algorithm.equals("SHA1"));
        ImportFormats.Result links=ImportFormats.parse(url+"\ninvalid\n"+"otpauth://hotp/Demo?secret="+secret+"&counter=9");
        check(links.entries.size()==2&&links.skipped==1);
        ImportFormats.Result aegis=ImportFormats.parse("{\"db\":{\"entries\":[{\"type\":\"totp\",\"issuer\":\"Example\",\"name\":\"Demo\",\"info\":{\"secret\":\""+secret+"\",\"algo\":\"SHA512\",\"digits\":8,\"period\":45}}]}}");
        check(aegis.entries.size()==1&&aegis.entries.get(0).period==45&&aegis.entries.get(0).algorithm.equals("SHA512"));
        ImportFormats.Result andotp=ImportFormats.parse("[{\"type\":\"HOTP\",\"label\":\"Demo\",\"issuer\":\"Example\",\"secret\":\""+secret+"\",\"algorithm\":\"SHA1\",\"digits\":6,\"counter\":7}]");
        check(andotp.entries.size()==1&&andotp.entries.get(0).counter==7);
        ImportFormats.Result twofas=ImportFormats.parse("{\"schemaVersion\":4,\"services\":[{\"name\":\"Example\",\"secret\":\""+secret+"\",\"otp\":{\"account\":\"Demo\",\"algorithm\":\"SHA256\",\"digits\":8,\"period\":60,\"tokenType\":\"TOTP\"}}]}");
        check(twofas.entries.size()==1&&twofas.entries.get(0).period==60);
        boolean rejected=false;try{ImportFormats.parse("{\"db\":\"encrypted sample\"}");}catch(ImportFormats.EncryptedUnsupported expected){rejected=true;}check(rejected);
        ByteArrayOutputStream row=new ByteArrayOutputStream();
        bytes(row,10,"12345678901234567890".getBytes(StandardCharsets.US_ASCII));bytes(row,18,"Demo".getBytes(StandardCharsets.UTF_8));
        bytes(row,26,"Example".getBytes(StandardCharsets.UTF_8));row.write(32);row.write(1);row.write(40);row.write(2);row.write(48);row.write(1);row.write(56);varint(row,9);
        ByteArrayOutputStream payload=new ByteArrayOutputStream();bytes(payload,10,row.toByteArray());payload.write(16);payload.write(1);payload.write(24);payload.write(2);payload.write(32);payload.write(1);
        String migration="otpauth-migration://offline?data="+java.net.URLEncoder.encode(java.util.Base64.getEncoder().encodeToString(payload.toByteArray()),"UTF-8");
        ImportFormats.Result g=GoogleMigration.parse(migration);check(g.entries.size()==1&&g.entries.get(0).counter==9&&g.entries.get(0).digits==8&&g.note.contains("2 of 2"));
        String qr="otpauth://totp/SyntheticImageAccount?secret="+secret+"&algorithm=SHA256&digits=8&period=45";
        BitMatrix matrix=new QRCodeWriter().encode(qr,BarcodeFormat.QR_CODE,512,512);
        int[] pixels=new int[512*512];byte[] gray=new byte[pixels.length];
        BufferedImage image=new BufferedImage(512,512,BufferedImage.TYPE_INT_RGB);
        for(int y=0;y<512;y++)for(int x=0;x<512;x++){int i=y*512+x;pixels[i]=matrix.get(x,y)?0xff000000:0xffffffff;gray[i]=(byte)(matrix.get(x,y)?0:255);image.setRGB(x,y,pixels[i]);}
        check(qr.equals(QrDecoder.decodePixels(512,512,pixels)));check(qr.equals(QrDecoder.decodeLuminance(512,512,gray)));
        for(int i=0;i<pixels.length;i++)pixels[i]=~pixels[i]|0xff000000;
        check(qr.equals(QrDecoder.decodePixels(512,512,pixels)));
        if(args.length>0)ImageIO.write(image,"png",new File(args[0]));
        System.out.println("OTP core synthetic checks: "+checks+" passed.");
    }
}
