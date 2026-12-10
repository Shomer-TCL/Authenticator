package com.shomer.authenticator;

import android.net.Uri;

import java.util.Locale;

/** Parses otpauth://totp/Issuer:account?secret=BASE32&issuer=Issuer URIs. */
public final class OtpAuthUri {
    private OtpAuthUri() {}

    public static TotpEntry parse(String s) {
        if (s == null) return null;
        try {
            Uri u = Uri.parse(s.trim());
            if (!"otpauth".equalsIgnoreCase(u.getScheme()) || !u.isHierarchical()
                    || !"totp".equalsIgnoreCase(u.getEncodedAuthority())) return null;
            for (String key : u.getQueryParameterNames()) {
                String standard = key.toLowerCase(Locale.ROOT);
                switch (standard) {
                    case "counter":
                        return null;
                    case "secret": case "issuer": case "algorithm": case "digits": case "period":
                        if (!standard.equals(key) || u.getQueryParameters(key).size() != 1) return null;
                        break;
                    default:
                        // Ignore vendor metadata such as image URLs; it is never loaded.
                        break;
                }
            }
            String algorithm = u.getQueryParameter("algorithm");
            String digits = u.getQueryParameter("digits");
            String period = u.getQueryParameter("period");
            if (algorithm != null && !TotpGenerator.ALGORITHM.equalsIgnoreCase(algorithm)) return null;
            if (digits != null && !Integer.toString(TotpGenerator.DIGITS).equals(digits)) return null;
            if (period != null && !Integer.toString(TotpGenerator.PERIOD).equals(period)) return null;

            String secret = u.getQueryParameter("secret");
            if (secret == null || secret.isEmpty()) return null;
            if (!Base32.isValid(secret)) return null;

            String label = u.getPath();
            if (label != null && label.startsWith("/")) label = label.substring(1);

            String issuer = u.getQueryParameter("issuer");
            String name;
            if (issuer != null && !issuer.isEmpty()) {
                String acct = label;
                if (acct != null && acct.contains(":"))
                    acct = acct.substring(acct.indexOf(':') + 1).trim();
                name = (acct == null || acct.isEmpty()) ? issuer : (issuer + " (" + acct + ")");
            } else if (label != null && !label.isEmpty()) {
                name = label;
            } else {
                name = "Account";
            }
            return new TotpEntry(name, secret);
        } catch (Exception e) {
            return null;
        }
    }
}
