package pl.h613sync;
import java.io.*;
import java.util.*;
import java.nio.charset.StandardCharsets;

final class Protocol {
    static boolean header(byte[] b,int function,int page){return b.length>=4&&Fit.u(b,0)==0xbc&&Fit.u(b,1)==function&&Fit.u(b,2)==1&&Fit.u(b,3)==page;}
    static byte[] list(){return new byte[]{(byte)0xbc,(byte)0xf1,1,0x42,9};}
    static boolean safeName(String name){return name.matches("[A-Za-z0-9_-]{1,64}\\.[Ff][Ii][Tt]");}
    static byte[] request(String name){
        if(!safeName(name))throw new IllegalArgumentException("Filename");
        byte[] n=name.getBytes(StandardCharsets.US_ASCII),b=new byte[23+n.length];
        b[0]=(byte)0xbc;b[1]=(byte)0xf1;b[2]=1;b[3]=0x25;b[4]=9;b[5]=0x10;b[6]=10;
        System.arraycopy(n,0,b,23,n.length);return b;
    }
    static List<String> names(byte[] b)throws IOException{
        Fit.need(header(b,0xf5,0x42)&&b.length>=9&&Fit.u(b,4)==9,"Invalid file list");
        List<String> result=new ArrayList<>();int p=9;
        while(p<b.length){int end=p;while(end<b.length&&b[end]!=0)end++;if(end>p){String s=new String(b,p,end-p,StandardCharsets.US_ASCII);Fit.need(safeName(s),"Unrecognized filename: "+s);result.add(s);}p=end+1;}
        return result;
    }
    static class Transfer {
        final String name; long length;int count;final TreeMap<Integer,byte[]> packets=new TreeMap<>();int bytes;
        Transfer(String n){name=n;}
        void metadata(byte[] b)throws IOException{
            Fit.need(header(b,0xf5,0x25)&&b.length>=23&&Fit.u(b,4)==9,"Invalid metadata");
            Fit.need(Fit.u(b,7)==0,"The strap reported error "+Fit.u(b,7));
            String n=new String(b,23,b.length-23,StandardCharsets.US_ASCII).replace("\u0000","");
            Fit.need(name.equals(n),"Response refers to a different file");
            length=Fit.le(b,11,4);count=(int)Fit.le(b,15,2);
            Fit.need(length>=16&&length<=25_000_000&&count>0,"Invalid size or packet count");
        }
        byte[] packet(byte[] b)throws IOException{
            Fit.need(header(b,0xf2,0x26)&&b.length>=8&&count>0,"Packet received without metadata");
            int idx=(int)Fit.le(b,4,2),n=(int)Fit.le(b,6,2);
            Fit.need(idx>=1&&idx<=count&&n>0&&n==b.length-8,"Invalid packet "+idx);
            byte[] data=Arrays.copyOfRange(b,8,b.length);byte[] old=packets.get(idx);
            if(old!=null){Fit.need(Arrays.equals(old,data),"Conflicting packets");return null;}
            packets.put(idx,data);bytes+=n;Fit.need(bytes<=length,"Too much data");
            if(packets.size()!=count)return null;
            Fit.need(bytes==length,"Incomplete file");ByteArrayOutputStream o=new ByteArrayOutputStream();
            for(byte[] p:packets.values())o.write(p,0,p.length);
            byte[] full=o.toByteArray();Fit.parse(full);return full;
        }
    }
}
