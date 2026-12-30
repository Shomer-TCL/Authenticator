package com.shomer.authenticator;

import java.util.Locale;

public final class Base32 {
    private static final String ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";

    private Base32() {}

    public static byte[] decode(String input) {
        if (input == null) throw new IllegalArgumentException("null input");
        String s = symbols(input);
        if (s.isEmpty()) return new byte[0];

        int outLen = (s.length() * 5) / 8;
        byte[] out = new byte[outLen];
        int buffer = 0;
        int bitsLeft = 0;
        int idx = 0;

        for (int i = 0; i < s.length(); i++) {
            int v = ALPHABET.indexOf(s.charAt(i));
            if (v < 0) throw new IllegalArgumentException("Invalid Base32 char: " + s.charAt(i));
            buffer = (buffer << 5) | v;
            bitsLeft += 5;
            if (bitsLeft >= 8) {
                bitsLeft -= 8;
                out[idx++] = (byte) ((buffer >> bitsLeft) & 0xFF);
            }
        }
        return out;
    }

    private static String symbols(String input) {
        String s = input.replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT);
        // Strip padding
        int eq = s.indexOf('=');
        if (eq >= 0) s = s.substring(0, eq);
        return s;
    }

    static boolean isAccountSecret(String input) {
        if(input==null||input.length()>4096)return false;
        String compact=input.replaceAll("[\\s-]","").toUpperCase(Locale.ROOT);
        if(!compact.matches("[A-Z2-7]+={0,6}"))return false;
        String bare=symbols(input);int rem=bare.length()%8;
        if(bare.length()<2||rem==1||rem==3||rem==6)return false;
        if(compact.length()!=bare.length()&&compact.length()%8!=0)return false;
        int bits=bare.length()*5%8;
        return bits==0||(ALPHABET.indexOf(bare.charAt(bare.length()-1))&((1<<bits)-1))==0;
    }
    static String normalized(String input){return symbols(input);}
    static String encode(byte[] bytes){
        StringBuilder out=new StringBuilder();int b=0,bits=0;
        for(byte x:bytes){b=(b<<8)|(x&255);bits+=8;while(bits>=5){bits-=5;out.append(ALPHABET.charAt((b>>bits)&31));}}
        if(bits!=0)out.append(ALPHABET.charAt((b<<(5-bits))&31));return out.toString();
    }

    public static boolean isValid(String input) {
        return hasValidSymbols(input, 1);
    }

    /** Manual Add should reject a value that decodes to zero bytes. */
    static boolean hasCompleteManualByte(String input) {
        return hasValidSymbols(input, 2);
    }

    private static boolean hasValidSymbols(String input, int minimumLength) {
        if (input == null) return false;
        String s = symbols(input);
        if (s.length() < minimumLength) return false;
        for (int i = 0; i < s.length(); i++) {
            if (ALPHABET.indexOf(s.charAt(i)) < 0) return false;
        }
        return true;
    }
}
