package com.shomer.authenticator;
import java.util.Objects;
public class TotpEntry {
    public String name,seed;
    public String issuer="", type="totp", algorithm="SHA1";
    public int digits=6,period=30;
    public long counter=0;
    public TotpEntry(){}
    public TotpEntry(String name,String seed){this.name=name;this.seed=seed;}
    TotpEntry copy(){TotpEntry e=new TotpEntry(name,seed);e.issuer=issuer;e.type=type;e.algorithm=algorithm;e.digits=digits;e.period=period;e.counter=counter;return e;}
    boolean isHotp(){return "hotp".equals(type);}
    boolean supportedParameters(){return ("totp".equals(type)||isHotp())&&("SHA1".equals(algorithm)||"SHA256".equals(algorithm)||"SHA512".equals(algorithm))&&digits>=6&&digits<=8&&period>=1&&period<=86400&&counter>=0;}
    boolean sameAccount(TotpEntry e){return e!=null&&Objects.equals(name,e.name)&&Objects.equals(seed,e.seed)&&Objects.equals(issuer,e.issuer)&&Objects.equals(type,e.type)&&Objects.equals(algorithm,e.algorithm)&&digits==e.digits&&period==e.period&&counter==e.counter;}
    String parameters(){return (isHotp()?"HOTP":"TOTP")+" · "+algorithm+" · "+digits+" digits"+(isHotp()?" · Counter "+counter:" · "+period+"s");}
}
