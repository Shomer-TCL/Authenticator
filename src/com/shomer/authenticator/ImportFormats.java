package com.shomer.authenticator;
import org.json.*;import java.util.*;
/** Bounded offline import; unsupported types/invalid rows cannot silently generate wrong codes. */
final class ImportFormats {
    static final int MAX_INPUT=4*1024*1024,MAX_ENTRIES=5000;
    static final class Result{
        final List<TotpEntry> entries=new ArrayList<>();int skipped;String format="",note="";
        void add(TotpEntry e){if(e==null||!e.supportedParameters()||!Base32.isAccountSecret(e.seed)||!OtpAuthUri.safeLabel(e.name)||!OtpAuthUri.safeLabel(e.issuer)||e.name.trim().isEmpty())skipped++;else entries.add(e);}
    }
    static final class EncryptedUnsupported extends Exception{}
    static Result parse(String content)throws Exception{
        if(content==null||content.length()>MAX_INPUT)throw new IllegalArgumentException();
        String s=content.trim();if(s.startsWith("\ufeff"))s=s.substring(1).trim();
        Result r=new Result();
        if(s.startsWith("[")){r.format="andOTP";rows(r,new JSONArray(s),o->provider(o,o,"label","algorithm"));}
        else if(s.startsWith("{")){
            JSONObject root=new JSONObject(s);
            if(root.has("db")){r.format="Aegis";if(!(root.get("db") instanceof JSONObject))throw new EncryptedUnsupported();
                rows(r,root.getJSONObject("db").getJSONArray("entries"),o->provider(o,o.getJSONObject("info"),"name","algo"));}
            else if(root.has("schemaVersion")&&(root.has("services")||root.has("servicesEncrypted"))){
                r.format="2FAS";if(root.has("servicesEncrypted")&&!root.isNull("servicesEncrypted"))throw new EncryptedUnsupported();
                int v=JsonCodec.integer(root,"schemaVersion");if(v<1||v>4)throw new IllegalArgumentException();rows(r,root.getJSONArray("services"),ImportFormats::twoFas);}
            else if(root.has("entries")){r.format="Shomer backup";if(root.has("v")){int v=JsonCodec.integer(root,"v");if(v!=1&&v!=2)throw new IllegalArgumentException();}
                rows(r,root.getJSONArray("entries"),JsonCodec::readEntry);}
            else throw new IllegalArgumentException();
        }else{
            r.format="OTP links";String[] lines=s.split("\\r?\\n",-1);if(lines.length>MAX_ENTRIES)throw new IllegalArgumentException();
            for(String line:lines){String link=line.trim();if(link.isEmpty())continue;
                if(link.toLowerCase(Locale.ROOT).startsWith("otpauth-migration://")){
                    try{Result b=GoogleMigration.parse(link);if(r.entries.size()+b.entries.size()>MAX_ENTRIES)throw new IllegalArgumentException();r.entries.addAll(b.entries);r.skipped+=b.skipped;if(!b.note.isEmpty())r.note="Google transfer may have more parts. Import each part separately.";}
                    catch(Exception bad){r.skipped++;}
                }else r.add(OtpAuthUri.parse(link));
            }
        }return r;
    }
    private interface Parser{TotpEntry read(JSONObject o)throws Exception;}
    private static void rows(Result r,JSONArray arr,Parser p){if(arr.length()>MAX_ENTRIES)throw new IllegalArgumentException();for(int i=0;i<arr.length();i++)try{r.add(p.read(arr.getJSONObject(i)));}catch(Exception bad){r.skipped++;}}
    private static TotpEntry provider(JSONObject row,JSONObject info,String name,String alg)throws Exception{
        TotpEntry e=OtpAuthUri.named(JsonCodec.string(row,name),row.has("issuer")?JsonCodec.string(row,"issuer"):"",JsonCodec.string(info,"secret"));
        e.type=JsonCodec.string(row,"type").toLowerCase(Locale.ROOT);e.algorithm=JsonCodec.string(info,alg).toUpperCase(Locale.ROOT);e.digits=JsonCodec.integer(info,"digits");
        if(e.isHotp())e.counter=JsonCodec.count(info,"counter");else e.period=JsonCodec.integer(info,"period");return e;
    }
    private static TotpEntry twoFas(JSONObject row)throws Exception{
        JSONObject info=row.getJSONObject("otp");String issuer=info.optString("issuer","");
        if(issuer.isEmpty())issuer=row.optString("name","");
        TotpEntry e=OtpAuthUri.named(info.optString("account",""),issuer,JsonCodec.string(row,"secret"));
        e.type=info.optString("tokenType","TOTP").toLowerCase(Locale.ROOT);e.algorithm=info.optString("algorithm","SHA1").toUpperCase(Locale.ROOT);
        e.digits=info.has("digits")?JsonCodec.integer(info,"digits"):6;
        if(e.isHotp())e.counter=info.has("counter")?JsonCodec.count(info,"counter"):0;else e.period=info.has("period")?JsonCodec.integer(info,"period"):30;
        return e;
    }
}
