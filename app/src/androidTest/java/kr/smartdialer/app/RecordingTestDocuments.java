package kr.smartdialer.app;

import android.database.MatrixCursor;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsProvider;
import android.provider.DocumentsContract.Document;
import android.provider.DocumentsContract.Root;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;

/** Standalone test-process provider; no user storage or Kotlin runtime dependency. */
public class RecordingTestDocuments extends DocumentsProvider {
    private File base() throws IOException {
        File base = new File(getContext().getCacheDir(), "recording-document-tests");
        base.mkdirs(); return base.getCanonicalFile();
    }
    private File file(String id) {
        try {
            File root = base(); File f = new File(root, id).getCanonicalFile();
            if (!f.equals(root) && !f.getPath().startsWith(root.getPath() + File.separator)) throw new SecurityException();
            return f;
        } catch (IOException e) { throw new IllegalStateException(e); }
    }
    @Override public boolean onCreate() { return true; }
    @Override public MatrixCursor queryRoots(String[] projection) {
        MatrixCursor c = new MatrixCursor(new String[]{Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_TITLE, Root.COLUMN_FLAGS});
        c.addRow(new Object[]{"tests", ".", "Recording test files", Root.FLAG_SUPPORTS_CREATE}); return c;
    }
    private MatrixCursor cursor(String[] projection) {
        return new MatrixCursor(projection != null ? projection : new String[]{Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_FLAGS});
    }
    private void row(MatrixCursor c, String id, File f) {
        Object[] values = new Object[c.getColumnCount()]; String[] columns = c.getColumnNames();
        for (int i=0; i<columns.length; i++) {
            switch(columns[i]) {
                case Document.COLUMN_DOCUMENT_ID: values[i]=id; break;
                case Document.COLUMN_DISPLAY_NAME: values[i]=f.getName(); break;
                case Document.COLUMN_MIME_TYPE: values[i]=f.isDirectory()?Document.MIME_TYPE_DIR:"audio/wav"; break;
                case Document.COLUMN_SIZE: values[i]=f.length(); break;
                case Document.COLUMN_FLAGS: values[i]=Document.FLAG_SUPPORTS_WRITE | Document.FLAG_SUPPORTS_DELETE | (f.isDirectory()?Document.FLAG_DIR_SUPPORTS_CREATE:0); break;
            }
        }
        c.addRow(values);
    }
    @Override public MatrixCursor queryDocument(String id, String[] projection) {
        MatrixCursor c=cursor(projection); row(c,id,file(id)); return c;
    }
    @Override public MatrixCursor queryChildDocuments(String id, String[] projection, String sort) {
        MatrixCursor c=cursor(projection); File[] files=file(id).listFiles();
        if(files!=null) for(File f: files) { try { row(c,base().toURI().relativize(f.toURI()).getPath(),f); } catch(IOException e) { throw new IllegalStateException(e); } }
        return c;
    }
    @Override public String createDocument(String parent, String mime, String name) {
        if(name.contains("/") || name.contains("\\")) throw new SecurityException();
        File f=new File(file(parent),name); int n=0;
        while(f.exists()) f=new File(file(parent),(++n)+"_"+name);
        try {
            if(!(Document.MIME_TYPE_DIR.equals(mime)?f.mkdir():f.createNewFile())) throw new IOException();
            return base().toURI().relativize(f.toURI()).getPath();
        } catch(IOException e) { throw new IllegalStateException(e); }
    }
    @Override public ParcelFileDescriptor openDocument(String id, String mode, CancellationSignal signal) throws FileNotFoundException { return ParcelFileDescriptor.open(file(id),ParcelFileDescriptor.parseMode(mode)); }
    @Override public void deleteDocument(String id) { File f=file(id); if(!f.isFile() || !f.delete()) throw new IllegalStateException(); }
    @Override public boolean isChildDocument(String parent, String child) { return file(child).getPath().startsWith(file(parent).getPath()+File.separator); }
}
