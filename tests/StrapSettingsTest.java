package pl.h613sync;
import java.util.Arrays;
public final class StrapSettingsTest {
    static byte[] hex(String s){
        byte[] b=new byte[s.length()/2];
        for(int i=0;i<b.length;i++)b[i]=(byte)Integer.parseInt(s.substring(i*2,i*2+2),16);
        return b;
    }
    static void check(boolean ok,String msg){if(!ok)throw new AssertionError(msg);}
    public static void main(String[] args){
        String[] replies={"BCF578E10100000000000000","BCF578E10101000000000000",
            "BCF578E10102010000000000","BCF578E10103B40000000000",
            "BCF578E10104B40000000000","BCF578E101052C0100000000"};
        int[] values={0,0,1,180,180,300};
        for(int i=0;i<values.length;i++){
            check(Arrays.equals(StrapSettings.read(i),hex("BCF178E1010"+i)),"read "+i);
            check(StrapSettings.response(hex(replies[i]),StrapSettings.READ,i)==values[i],"response "+i);
        }
        check(Arrays.equals(StrapSettings.write(StrapSettings.LED,1),hex("BCF278E3010101")),"LED on");
        check(Arrays.equals(StrapSettings.write(StrapSettings.LED,0),hex("BCF278E3010100")),"LED off");
        check(StrapSettings.response(hex("BCF578E30101010000000000"),StrapSettings.WRITE,1)==1,"write echo");
        check(StrapSettings.response(hex("BCF578E10101010000000000"),StrapSettings.READ,1)==1,"on verified");
        check(StrapSettings.response(hex("BCF578E10101000000000000"),StrapSettings.READ,1)==0,"off verified");
        check(Arrays.equals(StrapSettings.write(StrapSettings.OFFLINE,1),hex("BCF278E3010201")),"offline on");
        check(Arrays.equals(StrapSettings.write(StrapSettings.ALERT_BPM,180),hex("BCF278E30103B4")),"alert threshold");
        check(Arrays.equals(StrapSettings.write(StrapSettings.SLEEP,300),hex("BCF278E301052C01")),"sleep little endian");
        check(StrapSettings.response(hex("BCF578E10101"),StrapSettings.READ,1)==-1,"truncated");
        check(StrapSettings.response(hex(replies[1]),StrapSettings.READ,0)==-1,"incorrect field");
        check(StrapSettings.response(hex("BCF578E30101010000000000"),StrapSettings.READ,1)==-1,"echo is not read back");
        boolean rejected=false;try{StrapSettings.write(StrapSettings.MAX_HR,180);}catch(IllegalArgumentException ex){rejected=true;}
        check(rejected,"HRmax read-only");
        System.out.println("OK: six reads, LED write and verification, settings encoding and invalid packets");
    }
}
