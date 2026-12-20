package com.shomer.authenticator;

import java.nio.ByteBuffer;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

public final class TotpGenerator {
    static final int PERIOD = 30;
    static final int DIGITS = 6;

    static final String ALGORITHM = "SHA1";

    private TotpGenerator() {}

    public static String code(String base32Seed) {
        return codeAt(base32Seed, System.currentTimeMillis());
    }

    static String codeAt(String base32Seed, long nowMillis) {
        try {
            byte[] key = Base32.decode(base32Seed);
            long counter = nowMillis / 1000L / PERIOD;
            byte[] msg = ByteBuffer.allocate(8).putLong(counter).array();

            Mac mac = Mac.getInstance("Hmac" + ALGORITHM);
            mac.init(new SecretKeySpec(key, "Hmac" + ALGORITHM));
            byte[] hash = mac.doFinal(msg);

            int offset = hash[hash.length - 1] & 0x0F;
            int binary = ((hash[offset]     & 0x7F) << 24)
                       | ((hash[offset + 1] & 0xFF) << 16)
                       | ((hash[offset + 2] & 0xFF) <<  8)
                       |  (hash[offset + 3] & 0xFF);

            int otp = binary % (int) Math.pow(10, DIGITS);
            String s = Integer.toString(otp);
            while (s.length() < DIGITS) s = "0" + s;
            return s;
        } catch (Exception e) {
            return "------";
        }
    }

    static boolean isGeneratedCode(String value) {
        if (value == null || value.length() != DIGITS) return false;
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch < '0' || ch > '9') return false;
        }
        return true;
    }

    /** Seconds remaining in the current 30s window. */
    public static int secondsRemaining() {
        return secondsRemainingAt(System.currentTimeMillis());
    }

    static int secondsRemainingAt(long nowMillis) {
        return PERIOD - (int) (nowMillis / 1000L % PERIOD);
    }

    public static int period() { return PERIOD; }
}
