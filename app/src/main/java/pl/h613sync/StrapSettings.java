package pl.h613sync;

/** H613 settings protocol, reconstructed from observed BLE requests and responses. */
final class StrapSettings {
    static final int ALERT=0, LED=1, OFFLINE=2, ALERT_BPM=3, MAX_HR=4, SLEEP=5, COUNT=6;
    static final int READ=0xe1, WRITE=0xe3;
    static boolean valid(int field,int value){
        switch(field){
            case ALERT:case LED:case OFFLINE:return value==0||value==1;
            case ALERT_BPM:case MAX_HR:return value>=65&&value<=220;
            case SLEEP:return value>=60&&value<=15300&&value%60==0;
            default:return false;
        }
    }
    static byte[] read(int field){
        if(field<0||field>=COUNT)throw new IllegalArgumentException("Invalid setting");
        return new byte[]{(byte)0xbc,(byte)0xf1,0x78,(byte)READ,1,(byte)field};
    }
    static byte[] write(int field,int value){
        // HRmax and zone thresholds are intentionally read-only in H613 Sync.
        if(field==MAX_HR||!valid(field,value))throw new IllegalArgumentException("Invalid or read-only setting");
        return field==SLEEP
            ?new byte[]{(byte)0xbc,(byte)0xf2,0x78,(byte)WRITE,1,(byte)field,(byte)value,(byte)(value>>>8)}
            :new byte[]{(byte)0xbc,(byte)0xf2,0x78,(byte)WRITE,1,(byte)field,(byte)value};
    }
    static int response(byte[] b,int type,int field){
        if(field<0||field>=COUNT||b.length<(field==SLEEP?8:7)
            ||(b[0]&255)!=0xbc||(b[1]&255)!=0xf5||(b[2]&255)!=0x78
            ||(b[3]&255)!=type||b[4]!=1||(b[5]&255)!=field)return -1;
        int value=b[6]&255;
        if(field==SLEEP)value|=(b[7]&255)<<8;
        return valid(field,value)?value:-1;
    }
}
