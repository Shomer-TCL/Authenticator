package com.shomer.authenticator;
import java.net.URI;
import java.net.URLDecoder;
import java.util.*;
/** Decode Key URIs offline. Reject duplicate/malformed recognized options. */
public final class OtpAuthUri {
    private OtpAuthUri(){}
    public static TotpEntry parse(String s){
        if(s==null||s.length()>16384)return null;
        try {
            URI u=new URI(s.trim());String type=u.getRawAuthority();
            if(!"otpauth".equalsIgnoreCase(u.getScheme())||u.isOpaque()||u.getRawFragment()!=null||!("totp".equalsIgnoreCase(type)||"hotp".equalsIgnoreCase(type)))return null;
            Map<String,String> p=new HashMap<>();String q=u.getRawQuery();if(q==null)return null;
            for(String part:q.split("&",-1)){
                int i=part.indexOf('=');if(i<=0)return null;
                String key=decode(part.substring(0,i));String k=key.toLowerCase(Locale.ROOT);
                switch(k){case "secret":case "issuer":case "algorithm":case "digits":case "period":case "counter":
                    if(!key.equals(k)||p.containsKey(k))return null;p.put(k,decode(part.substring(i+1)));break;default:break;}
            }
            String secret=p.get("secret");if(!Base32.isAccountSecret(secret))return null;
            String path=u.getRawPath(), label=path==null?"":decode(path.startsWith("/")?path.substring(1):path);
            String issuer=option(p,"issuer",""), account=label;
            if(label.contains(":")){
                String prefix=label.substring(0,label.indexOf(':')).trim();
                account=label.substring(label.indexOf(':')+1).trim();
                if(issuer.isEmpty())issuer=prefix;else if(!prefix.isEmpty()&&!issuer.equals(prefix))return null;
            }
            TotpEntry e=named(account,issuer,secret);e.type=type.toLowerCase(Locale.ROOT);
            e.algorithm=option(p,"algorithm","SHA1").toUpperCase(Locale.ROOT);
            e.digits=number(option(p,"digits","6"),8);e.period=number(option(p,"period","30"),86400);
            if(e.isHotp()){if(!p.containsKey("counter")||p.containsKey("period"))return null;e.counter=unsigned(p.get("counter"));}
            else if(p.containsKey("counter"))return null;
            return e.supportedParameters()?e:null;
        }catch(Exception bad){return null;}
    }
    static TotpEntry named(String account,String issuer,String seed){
        if(!safeLabel(account)||!safeLabel(issuer)||!Base32.isAccountSecret(seed))throw new IllegalArgumentException();
        String name=issuer.isEmpty()?account:account.isEmpty()?issuer:issuer+" ("+account+")";
        TotpEntry e=new TotpEntry(name.isEmpty()?"Account":name,Base32.normalized(seed));e.issuer=issuer;return e;
    }
    static String decode(String s)throws Exception{return URLDecoder.decode(s.replace("+","%2B"),"UTF-8");}
    static boolean safeLabel(String s){if(s==null||s.length()>512)return false;for(int i=0;i<s.length();i++)if(Character.isISOControl(s.charAt(i)))return false;return true;}
    static long unsigned(String s){if(s==null||!s.matches("[0-9]{1,19}"))throw new IllegalArgumentException();return Long.parseLong(s);}
    static int number(String s,int max){long n=unsigned(s);if(n>max)throw new IllegalArgumentException();return (int)n;}
    static String option(Map<String,String> p,String k,String d){String v=p.get(k);return v==null?d:v;}
}
