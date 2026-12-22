package pl.h613sync;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Arrays;

/** SRAP device information only. No OTA commands. */
final class FirmwareIdentity {
    static final int BASIC=0x11, IDENTITY=0x13, NODE=0x01;
    static final int[] PAGES={BASIC,IDENTITY,NODE};
    int manufacturer=-1, product=-1, config=-1, hardware=-1, nodeId=-1, nodeAddress=-1;
    String productVersion="", nodeVersion="", serial="";
    boolean nodeBoot;
    static byte[] read(int page) {
        int length=page==BASIC?17:page==IDENTITY?35:page==NODE?9:-1;
        if(length<0)throw new IllegalArgumentException("Invalid information page");
        byte[] b=new byte[4+length];
        b[0]=(byte)0xbc;b[1]=(byte)0xf1;b[2]=1;b[3]=(byte)page;
        return b;
    }
    static int u(byte[] b,int i){return b[i]&255;}
    static int le16(byte[] b,int i){return u(b,i)|(u(b,i+1)<<8);}
    static String version(int primary,int secondary){return String.format(Locale.ROOT,"%.3f",(primary*100+secondary)/1000.0);}
    static String ascii(byte[] b,int start,int end){
        int n=start;while(n<end&&b[n]!=0&&(b[n]&255)!=255)n++;
        return new String(Arrays.copyOfRange(b,start,n),StandardCharsets.US_ASCII).trim();
    }
    boolean accept(int page,byte[] b){
        if(b.length<4||u(b,1)!=0xf5||u(b,2)!=1||u(b,3)!=page)return false;
        if(page==BASIC&&b.length>=12&&u(b,0)==0xbc){
            manufacturer=le16(b,8);product=le16(b,10);config=u(b,6);hardware=u(b,7);
            productVersion=version(u(b,4),u(b,5));
            return manufacturer==107&&product==340;
        }
        if(page==IDENTITY&&b.length>=20&&u(b,0)==0xbc){
            serial=ascii(b,20,Math.min(b.length,39));
            return serial.matches("[A-Za-z0-9_-]{5,32}");
        }
        if(page==NODE&&b.length>=13){
            nodeAddress=u(b,4)&127;nodeId=le16(b,5);nodeBoot=(u(b,4)&128)!=0;
            // Node payload begins after the frame header; firmware is secondary then primary.
            nodeVersion=version(u(b,12),u(b,11));
            // Node status is encoded in the first payload byte, not the frame address.
            return nodeId>0&&nodeId!=65535;
        }
        return false;
    }
    String diagnostic(){
        return "Manufacturer: "+manufacturer+"\nProduct ID: "+product+"\nConfiguration: "+config+"\nHardware: "+hardware+"\nProduct version: "+productVersion+"\nNode ID: "+nodeId+"\nNode address: "+nodeAddress+"\nNode version: "+nodeVersion+"\nNode boot flag: "+nodeBoot;
    }
    boolean complete(){return manufacturer==107&&product==340&&config>=0&&hardware>=0&&!productVersion.isEmpty()&&!serial.isEmpty()&&nodeId>=0&&!nodeVersion.isEmpty();}
}
