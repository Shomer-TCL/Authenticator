package com.shomer.authenticator;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;

import com.shomer.authenticator.dpad.SoftKeys;

/** Confirm the account label without ever putting the OTP seed into the UI. */
final class OtpImportDialog {
    private OtpImportDialog() {}

    static AlertDialog show(Activity activity, TotpEntry entry, final Runnable onConfirm) {
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(R.string.import_confirm_title)
                .setMessage(entry.name+"\n"+entry.parameters())
                .setNegativeButton(R.string.btn_cancel, null)
                .setPositiveButton(R.string.soft_add, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) { onConfirm.run(); }
                })
                .show();
        SoftKeys.wire(dialog);
        return dialog;
    }
}
