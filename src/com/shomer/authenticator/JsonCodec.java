package com.shomer.authenticator;
import org.json.*;import java.util.*;
/** v1 defaults remain readable; v2 stores all OTP parameters. */
public final class JsonCodec {
    private JsonCodec(){}
    public static String serialize(List<TotpEntry> entries)throws Exception{
        JSONArray arr=new JSONArray();for(TotpEntry e:entries){
            JSONObject o=new JSONObject();o.put("name",e.name==null?"":e.name);o.put("seed",e.seed==null?"":e.seed);
            o.put("type",e.type);o.put("issuer",e.issuer);o.put("algorithm",e.algorithm);o.put("digits",e.digits);o.put("period",e.period);o.put("counter",e.counter);arr.put(o);
        }JSONObject root=new JSONObject();root.put("v",2);root.put("entries",arr);return root.toString();
    }
    static String string(JSONObject o,String k)throws Exception{Object v=o.get(k);if(!(v instanceof String))throw new IllegalArgumentException();return (String)v;}
    static long count(JSONObject o,String k)throws Exception{Object v=o.get(k);if(!(v instanceof Integer||v instanceof Long))throw new IllegalArgumentException();return ((Number)v).longValue();}
    static int integer(JSONObject o,String k)throws Exception{long v=count(o,k);if(v<Integer.MIN_VALUE||v>Integer.MAX_VALUE)throw new IllegalArgumentException();return(int)v;}
    static TotpEntry readEntry(JSONObject o)throws Exception{
        TotpEntry e=new TotpEntry(string(o,"name"),string(o,"seed"));
        if(o.has("issuer"))e.issuer=string(o,"issuer");if(o.has("type"))e.type=string(o,"type");
        if(o.has("algorithm"))e.algorithm=string(o,"algorithm");if(o.has("digits"))e.digits=integer(o,"digits");
        if(o.has("period"))e.period=integer(o,"period");if(o.has("counter"))e.counter=count(o,"counter");
        if(!e.supportedParameters())throw new IllegalArgumentException();return e;
    }
    static List<TotpEntry> parseVault(String json)throws Exception{
        JSONObject root=new JSONObject(json);if(root.has("v")){int v=integer(root,"v");if(v!=1&&v!=2)throw new IllegalArgumentException();}
        JSONArray arr=root.getJSONArray("entries");List<TotpEntry> out=new ArrayList<>();
        for(int i=0;i<arr.length();i++)out.add(readEntry(arr.getJSONObject(i)));return out;
    }
    public static List<TotpEntry> parse(String json)throws Exception{return parseVault(json);}
}
