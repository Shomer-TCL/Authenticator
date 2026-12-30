package com.shomer.authenticator;
import java.net.URI;import java.nio.charset.StandardCharsets;import java.util.Arrays;
/** Explicit Google transfer protobuf; never reads other apps' private storage. */
final class GoogleMigration {
    static ImportFormats.Result parse(String text)throws Exception{
        if(text==null||text.length()>262144)throw new IllegalArgumentException();
        URI u=new URI(text.trim());
        if(!"otpauth-migration".equalsIgnoreCase(u.getScheme())||!"offline".equalsIgnoreCase(u.getRawAuthority())||u.getRawFragment()!=null||u.getRawQuery()==null)throw new IllegalArgumentException();
        String data=null;for(String p:u.getRawQuery().split("&"))if(p.startsWith("data=")){if(data!=null)throw new IllegalArgumentException();data=OtpAuthUri.decode(p.substring(5));}
        if(data==null)throw new IllegalArgumentException();Reader r=new Reader(decode64(data));
        ImportFormats.Result out=new ImportFormats.Result();out.format="Google transfer";long size=1,index=0,version=0;int count=0;
        try{
            while(r.more()){int tag=r.tag();switch(tag){
            case 10:if(++count>ImportFormats.MAX_ENTRIES)throw new IllegalArgumentException();byte[] b=r.bytes();try{out.add(entry(new Reader(b)));}catch(Exception bad){out.skipped++;}finally{Arrays.fill(b,(byte)0);}break;
            case 16:version=r.varint();break;case 24:size=r.varint();break;case 32:index=r.varint();break;default:r.skip(tag);}}
            if(version<0||version>1||size<1||size>1000||index<0||index>=size||count==0)throw new IllegalArgumentException();
            if(size>1)out.note="Part "+(index+1)+" of "+size+". Import the remaining QR codes separately.";return out;
        }finally{Arrays.fill(r.data,(byte)0);}
    }
    private static byte[] decode64(String s){
        // Standard transfer payload Base64, optionally URL-safe and unpadded.
        String t=s.replace('-','+').replace('_','/');
        if(!t.matches("[A-Za-z0-9+/]+={0,2}")||t.length()%4==1)throw new IllegalArgumentException();
        int end=t.indexOf('=');if(end<0)end=t.length();else if(t.length()%4!=0)throw new IllegalArgumentException();
        java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();int buffer=0,bits=0;
        String alphabet="ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        for(int i=0;i<end;i++){buffer=(buffer<<6)|alphabet.indexOf(t.charAt(i));bits+=6;if(bits>=8){bits-=8;out.write((buffer>>bits)&255);}}
        if(bits==6||(bits!=0&&(buffer&((1<<bits)-1))!=0))throw new IllegalArgumentException();return out.toByteArray();
    }
    static TotpEntry entry(Reader r){
        byte[] secret=null;String name="",issuer="";long alg=0,digits=0,type=0,counter=0;
        while(r.more()){int tag=r.tag();switch(tag){case 10:secret=r.bytes();break;case 18:name=r.string();break;case 26:issuer=r.string();break;case 32:alg=r.varint();break;case 40:digits=r.varint();break;case 48:type=r.varint();break;case 56:counter=r.varint();break;default:r.skip(tag);}}
        if(secret==null||secret.length==0||secret.length>2048)throw new IllegalArgumentException();
        String seed=Base32.encode(secret);Arrays.fill(secret,(byte)0);TotpEntry e=OtpAuthUri.named(name,issuer,seed);
        if(alg<=1&&alg>=0)e.algorithm="SHA1";else if(alg==2)e.algorithm="SHA256";else if(alg==3)e.algorithm="SHA512";else throw new IllegalArgumentException();
        if(digits<=1&&digits>=0)e.digits=6;else if(digits==2)e.digits=8;else throw new IllegalArgumentException();
        if(type==1){e.type="hotp";e.counter=counter;}else if(type!=2)throw new IllegalArgumentException();return e;
    }
    static final class Reader{
        final byte[] data;int pos;Reader(byte[] data){this.data=data;}boolean more(){return pos<data.length;}
        long varint(){long n=0;for(int shift=0;shift<=63;shift+=7){if(!more())throw new IllegalArgumentException();int b=data[pos++]&255;if(shift==63&&(b&254)!=0)throw new IllegalArgumentException();n|=((long)(b&127))<<shift;if((b&128)==0)return n;}throw new IllegalArgumentException();}
        int tag(){long x=varint();if(x<8||x>Integer.MAX_VALUE)throw new IllegalArgumentException();return(int)x;}
        byte[] bytes(){long n=varint();if(n<0||n>data.length-pos)throw new IllegalArgumentException();byte[] b=Arrays.copyOfRange(data,pos,pos+(int)n);pos+=(int)n;return b;}
        String string(){return new String(bytes(),StandardCharsets.UTF_8);}
        void skip(int t){switch(t&7){case 0:varint();return;case 1:advance(8);return;case 2:long n=varint();if(n<0||n>Integer.MAX_VALUE)throw new IllegalArgumentException();advance((int)n);return;case 5:advance(4);return;default:throw new IllegalArgumentException();}}
        void advance(int n){if(n<0||n>data.length-pos)throw new IllegalArgumentException();pos+=n;}
    }
}
