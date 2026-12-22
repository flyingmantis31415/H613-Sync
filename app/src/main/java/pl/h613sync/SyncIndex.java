package pl.h613sync;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.util.*;

final class SyncIndex {
    static final String DELETED="!deleted";
    static String fingerprint(Fit.Workout w){
        try {
            MessageDigest md=MessageDigest.getInstance("SHA-256");
            ByteBuffer b=ByteBuffer.allocate(16);
            b.putLong(w.start).putLong(w.end);md.update(b.array());
            for(Fit.Sample s:w.samples){b.clear();b.putLong(s.time).putInt(s.hr).putInt(0);md.update(b.array());}
            StringBuilder hex=new StringBuilder();for(byte x:md.digest())hex.append(String.format(Locale.ROOT,"%02x",x&255));return hex.toString();
        }catch(Exception e){throw new IllegalStateException(e);}
    }
    static String association(String address,String filename){return "synced_"+address.toUpperCase(Locale.ROOT)+"_"+filename.toUpperCase(Locale.ROOT);}
    static boolean legacyDeviceName(String filename,Fit.Workout w){return filename.equalsIgnoreCase(Long.toHexString(w.start+Fit.EPOCH)+".fit");}
    static String freeName(String desired,Set<String> occupied){
        if(!occupied.contains(desired))return desired;String base=desired.substring(0,desired.length()-4);
        for(int i=2;i<100000;i++){String candidate=base+"-"+i+".fit";if(!occupied.contains(candidate))return candidate;}
        throw new IllegalStateException("Too many files with the same name");
    }
}
