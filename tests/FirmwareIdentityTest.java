package pl.h613sync;

public final class FirmwareIdentityTest {
    static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    static byte[] hex(String s){s=s.replace(" ","");byte[] b=new byte[s.length()/2];for(int i=0;i<b.length;i++)b[i]=(byte)Integer.parseInt(s.substring(i*2,i*2+2),16);return b;}
    public static void main(String[] args){
        FirmwareIdentity i=new FirmwareIdentity();
        byte[] basic=hex("BC F5 01 11 05 01 81 01 6B 00 54 01 48 36 31 33 00 00 00 00 00");
        check(i.accept(0x11,basic),"SPU identity");
        check(i.manufacturer==107&&i.product==340&&i.config==129&&i.hardware==1,"SPU fields");
        check(i.productVersion.equals("0.501"),"SPU version encoding");
        byte[] id=new byte[39];id[0]=(byte)0xbc;id[1]=(byte)0xf5;id[2]=1;id[3]=0x13;
        byte[] serial="TEST-12345678901234".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        System.arraycopy(serial,0,id,20,serial.length);
        check(i.accept(0x13,id)&&i.serial.equals("TEST-12345678901234"),"serial");
        check(i.accept(1,hex("80 F5 01 01 3C 3C 00 6B 00 01 01 05 01")),"node");
        check(i.nodeVersion.equals("0.105")&&i.nodeId==60&&i.nodeAddress==60&&!i.nodeBoot,"node fields");
        check(i.complete(),"complete identity");
        check(!i.accept(0x11,new byte[3]),"reject short frame");
        check(FirmwareIdentity.read(0x11).length==21&&FirmwareIdentity.read(0x13).length==39&&FirmwareIdentity.read(1).length==13,"read lengths");
        check((FirmwareIdentity.read(0x11)[1]&255)==0xf1,"read-only function code");
        System.out.println("OK: firmware identity fields and read-only packets");
    }
}
