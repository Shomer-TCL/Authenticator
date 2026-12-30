package com.shomer.authenticator;
import android.app.Activity;import android.app.AlertDialog;import android.widget.Toast;import java.util.List;import com.shomer.authenticator.dpad.SoftKeys;
final class ImportReview {
    static AlertDialog show(Activity a,ImportFormats.Result result,Runnable onSaved){
        if(result.entries.isEmpty())return null;
        final List<TotpEntry> rows;
        try{rows=EntryStore.newRows(a,result.entries);}
        catch(Exception bad){Toast.makeText(a,R.string.backup_vault_write_failed,Toast.LENGTH_LONG).show();return null;}
        if(rows.isEmpty()){Toast.makeText(a,R.string.backup_no_new_accounts,Toast.LENGTH_LONG).show();return null;}
        StringBuilder msg=new StringBuilder(result.format).append("\n").append(rows.size()).append(" new, ").append(result.entries.size()-rows.size()).append(" duplicate, ").append(result.skipped).append(" invalid or unsupported.\n");
        if(!result.note.isEmpty())msg.append(result.note).append("\n");
        for(int i=0;i<Math.min(20,rows.size());i++)msg.append("\n").append(rows.get(i).name).append("\n").append(rows.get(i).parameters());
        if(rows.size()>20)msg.append("\n… and ").append(rows.size()-20).append(" more.");
        AlertDialog d=SoftKeys.wire(new AlertDialog.Builder(a).setTitle("Review import").setMessage(msg.toString()).setNegativeButton(R.string.btn_cancel,null).setPositiveButton("Import",null).show());
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            try{int n=EntryStore.appendReviewed(a,rows);Toast.makeText(a,n==0?a.getString(R.string.backup_no_new_accounts):a.getResources().getQuantityString(R.plurals.backup_imported,n,n),Toast.LENGTH_LONG).show();d.dismiss();if(onSaved!=null)onSaved.run();}
            catch(Exception bad){Toast.makeText(a,R.string.backup_vault_write_failed,Toast.LENGTH_LONG).show();}
        });return d;
    }
}
