package com.shomer.authenticator;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.AtomicFile;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** The committed vault's format header is the source of truth for how to unlock it. */
public final class EntryStore {
    private static final String FILE = "entries.enc";
    private static final String LEGACY_PLAIN = "entries.json";
    private static final String PREFS = "totp";
    private static final String KEY_HAS_PASSWORD = "has_password";

    private static char[] activePassword;

    private EntryStore() {}

    public static synchronized void clearActivePassword() {
        if (activePassword != null) Arrays.fill(activePassword, '\0');
        activePassword = null;
    }

    public static synchronized boolean hasActivePassword() { return activePassword != null; }

    private static void rememberPassword(char[] password) {
        clearActivePassword();
        activePassword = password.clone();
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static AtomicFile vault(Context ctx) {
        return new AtomicFile(new File(ctx.getFilesDir(), FILE));
    }

    private static boolean vaultExists(AtomicFile vault) {
        File f = vault.getBaseFile();
        // Android versions use .bak and/or .new. If an interrupted write left only a
        // sidecar, openRead must recover it or fail; never treat it as a new vault.
        return f.exists() || new File(f.getPath() + ".bak").exists()
                || new File(f.getPath() + ".new").exists();
    }

    private static String readWire(AtomicFile vault) throws IOException {
        try (FileInputStream in = vault.openRead()) {
            return readAll(in);
        }
    }

    private static String readFormat(AtomicFile file) throws IOException {
        if (!vaultExists(file)) return null;
        try (FileInputStream in = file.openRead()) {
            // Both existing formats have a six-byte header.
            byte[] header = new byte[CryptoUtil.MAGIC_PW.length()];
            for (int i = 0; i < header.length; i++) {
                int b = in.read();
                if (b < 0) throw new IOException("Incomplete vault header");
                header[i] = (byte) b;
            }
            String format = new String(header, StandardCharsets.UTF_8);
            if (CryptoUtil.MAGIC_PW.equals(format) || CryptoUtil.MAGIC_KS.equals(format)) {
                return format;
            }
            throw new IOException("Unknown vault format");
        }
    }

    public static synchronized boolean isPasswordEnabled(Context ctx) {
        try {
            String format = readFormat(vault(ctx));
            if (format != null) return CryptoUtil.MAGIC_PW.equals(format);
        } catch (IOException ignored) {
            // Presentation only: actual reads/writes fail closed.
        }
        return prefs(ctx).getBoolean(KEY_HAS_PASSWORD, false);
    }

    /** Only a readable password header warrants an unlock prompt, not the old mode preference. */
    static synchronized List<TotpEntry> openForDisplay(Context ctx) throws Exception {
        if (CryptoUtil.MAGIC_PW.equals(readFormat(vault(ctx))) && activePassword == null) {
            throw new VaultPresentation.Locked();
        }
        return load(ctx);
    }

    public static synchronized List<TotpEntry> load(Context ctx) throws Exception {
        AtomicFile file = vault(ctx);
        try {
            if (!vaultExists(file)) {
                if (prefs(ctx).getBoolean(KEY_HAS_PASSWORD, false)) {
                    throw new IOException("Missing password-protected vault");
                }
                File legacy = new File(ctx.getFilesDir(), LEGACY_PLAIN);
                if (!legacy.exists()) return new ArrayList<>();
                List<TotpEntry> entries = JsonCodec.parseVault(readAll(legacy));
                writeVault(ctx, file, entries, null);
                return entries;
            }
            String wire = readWire(file);
            if (wire.startsWith(CryptoUtil.MAGIC_PW)) {
                if (activePassword == null) throw new IOException("Vault is locked");
                return JsonCodec.parseVault(CryptoUtil.decryptWithPassword(wire, activePassword));
            }
            if (wire.startsWith(CryptoUtil.MAGIC_KS)) {
                return JsonCodec.parseVault(CryptoUtil.decryptWithKeystore(wire));
            }
            throw new IOException("Unknown vault format");
        } catch (Exception cause) {
            throw new IOException("Could not read the vault. Existing accounts were not changed.", cause);
        }
    }

    /** Never replace an existing vault without first successfully reading it. */
    public static synchronized void save(Context ctx, List<TotpEntry> entries) throws Exception {
        load(ctx);
        writeReadableVault(ctx, entries);
    }

    /** Check the exact ordered prompt snapshot before writing, under the same vault lock. */
    static synchronized boolean removeIfUnchanged(Context ctx, List<TotpEntry> shown,
                                                   boolean[] checked) throws Exception {
        List<TotpEntry> live = load(ctx);
        List<TotpEntry> retained = VaultRemoval.retainedIfUnchanged(shown, live, checked);
        if (retained == null) return false;
        if (retained.size() != live.size()) writeReadableVault(ctx, retained);
        return true;
    }

    /** Atomic additions from a reviewed batch; existing HOTP counters are never rewound. */
    static synchronized List<TotpEntry> newRows(Context c,List<TotpEntry> incoming)throws Exception{
        java.util.Set<String> seen=new java.util.HashSet<>();
        for(TotpEntry e:load(c))seen.add(key(e));
        List<TotpEntry> result=new ArrayList<>();
        for(TotpEntry e:incoming)if(seen.add(key(e)))result.add(e.copy());
        return result;
    }
    static synchronized int appendReviewed(Context c,List<TotpEntry> incoming)throws Exception{
        List<TotpEntry> live=load(c),add=newRows(c,incoming);live.addAll(add);
        if(!add.isEmpty())writeReadableVault(c,live);return add.size();
    }
    private static String key(TotpEntry e){
        String seed=e.seed==null?"":Base32.normalized(e.seed);
        return e.name.length()+":"+e.name+seed.length()+":"+seed+":"+e.type+":"+e.algorithm+":"+e.digits+":"+(e.isHotp()?0:e.period);
    }
    static synchronized boolean replaceIfUnchanged(Context c,TotpEntry expected,TotpEntry replacement)throws Exception{
        List<TotpEntry> live=load(c);int match=-1;
        for(int i=0;i<live.size();i++)if(live.get(i).sameAccount(expected)){if(match>=0)return false;match=i;}
        if(match<0)return false;
        if(replacement.isHotp()&&expected.isHotp()&&java.util.Objects.equals(expected.seed,replacement.seed)&&replacement.counter<expected.counter)
            throw new IOException("Counter cannot go backwards");
        live.set(match,replacement.copy());writeReadableVault(c,live);return true;
    }

    private static void writeReadableVault(Context ctx, List<TotpEntry> entries) throws Exception {
        AtomicFile file = vault(ctx);
        boolean passwordMode = CryptoUtil.MAGIC_PW.equals(readFormat(file));
        if (passwordMode && activePassword == null) throw new IOException("Vault is locked");
        writeVault(ctx, file, entries, passwordMode ? activePassword : null);
    }

    public static synchronized void unlock(Context ctx, char[] password) throws Exception {
        String wire = readWire(vault(ctx));
        if (!wire.startsWith(CryptoUtil.MAGIC_PW)) throw new IOException("Not a password vault");
        JsonCodec.parseVault(CryptoUtil.decryptWithPassword(wire, password));
        rememberPassword(password);
    }

    public static synchronized void enablePassword(Context ctx, char[] password) throws Exception {
        if (password == null || password.length == 0) throw new IOException("Password required");
        List<TotpEntry> entries = load(ctx);
        writeVault(ctx, vault(ctx), entries, password);
        rememberPassword(password);
    }

    public static synchronized void disablePassword(Context ctx) throws Exception {
        List<TotpEntry> entries = load(ctx);
        writeVault(ctx, vault(ctx), entries, null);
        clearActivePassword();
    }

    private static void writeVault(Context ctx, AtomicFile file, List<TotpEntry> entries,
                                   char[] password) throws Exception {
        String json = JsonCodec.serialize(entries);
        String wire = password == null ? CryptoUtil.encryptWithKeystore(json)
                : CryptoUtil.encryptWithPassword(json, password);

        FileOutputStream out = file.startWrite();
        try {
            out.write(wire.getBytes(StandardCharsets.UTF_8));
            // Detect sync errors before AtomicFile can rename the replacement.
            out.getFD().sync();
        } catch (IOException | RuntimeException e) {
            file.failWrite(out);
            throw e;
        }
        file.finishWrite(out);
        // AtomicFile can log finalization errors instead of throwing them.
        if (!wire.equals(readWire(file))) throw new IOException("Vault update did not commit");

        // The header and encrypted payload changed together. Update this old
        // preference only as a fallback for displaying or detecting a missing vault.
        prefs(ctx).edit().putBoolean(KEY_HAS_PASSWORD, password != null).apply();
        new File(ctx.getFilesDir(), LEGACY_PLAIN).delete();
    }

    public static String readAll(File f) throws IOException {
        try (FileInputStream in = new FileInputStream(f)) {
            return readAll(in);
        }
    }

    public static String readAll(InputStream in) throws IOException {
        if (in == null) throw new IOException("Unable to open input");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) != -1) {if(n==0||out.size()+n>16*1024*1024)throw new IOException("Input too large or stalled");out.write(buf,0,n);}
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
}
