package pl.h613sync;
import java.io.*;
import java.util.*;
import java.time.*;

final class Fit {
    static final long EPOCH=631065600L;
    static int u(byte[] b,int p){return b[p]&255;}
    static long le(byte[] b,int p,int n){long v=0; for(int i=0;i<n;i++)v|=(long)u(b,p+i)<<(8*i);return v;}
    static long number(byte[] b,int p,int n,boolean big){long v=0;for(int i=0;i<n;i++)v|=(long)u(b,p+(big?n-1-i:i))<<(8*i);return v;}
    static int crc(byte[] b,int n){int c=0;for(int j=0;j<n;j++){c^=u(b,j);for(int i=0;i<8;i++)c=(c&1)!=0?(c>>>1)^0xa001:c>>>1;}return c;}
    static void need(boolean yes,String message)throws IOException{if(!yes)throw new IOException(message);}
    static class Sample {final long time;final int hr;Sample(long t,int h){time=t;hr=h;}}
    static class Workout {
        long start,end,serial=0; int manufacturer=107,product=340; Integer recordedCalories;
        final List<Sample> samples=new ArrayList<>();
        long duration(){return end-start;}
        int min(){return samples.stream().mapToInt(s->s.hr).min().orElse(0);}
        int max(){return samples.stream().mapToInt(s->s.hr).max().orElse(0);}
        int avg(){return (int)Math.round(samples.stream().mapToInt(s->s.hr).average().orElse(0));}
        Instant instant(){return Instant.ofEpochSecond(start+EPOCH);}
    }
    static class Def {int global;boolean big;int[][] fields;int devLength;}
    static Workout parse(byte[] b)throws IOException{
        need(b.length>=14,"FIT file too short");int header=u(b,0);
        need(header>=12 && header<=b.length-2 && b[8]=='.'&&b[9]=='F'&&b[10]=='I'&&b[11]=='T',"Invalid FIT header");
        long length=le(b,4,4);need(length+b[0]+2==b.length,"FIT file size mismatch");
        need(crc(b,b.length)==0,"Invalid FIT CRC");
        if(header==14)need(crc(b,14)==0||le(b,12,2)==0,"Invalid header CRC");
        Def[] defs=new Def[16];Workout w=new Workout();int p=header,limit=b.length-2;long prev=-1;
        while(p<limit){
            int h=u(b,p++);boolean compressed=(h&128)!=0;int local=compressed?(h>>5)&3:h&15;
            if(!compressed&&(h&64)!=0){
                need(p+5<=limit,"Truncated FIT definition");Def d=new Def();d.big=u(b,p+1)==1;d.global=(int)number(b,p+2,2,d.big);int n=u(b,p+4);p+=5;
                need(p+n*3<=limit,"Truncated FIT fields");d.fields=new int[n][3];
                for(int i=0;i<n;i++){for(int k=0;k<3;k++)d.fields[i][k]=u(b,p++);}
                if((h&32)!=0){need(p<limit,"Missing developer fields");int count=u(b,p++);need(p+count*3<=limit,"Truncated developer fields");for(int i=0;i<count;i++){d.devLength+=u(b,p+1);p+=3;}}
                defs[local]=d;continue;
            }
            Def d=defs[local];need(d!=null,"Missing message definition");Map<Integer,Long> m=new HashMap<>();
            if(compressed){need(prev>=0,"Missing base timestamp");long t=(prev&~31L)|(h&31);if(t<prev)t+=32;m.put(253,t);}
            for(int[] f:d.fields){if(compressed&&f[0]==253)continue;need(p+f[1]<=limit,"Truncated record");if(f[1]>0&&f[1]<=4)m.put(f[0],number(b,p,f[1],d.big));p+=f[1];}
            need(p+d.devLength<=limit,"Truncated developer data");p+=d.devLength;
            if(m.containsKey(253)&&m.get(253)<0xffffffffL)prev=m.get(253);
            if(d.global==0){w.serial=m.getOrDefault(3,0L);w.manufacturer=m.getOrDefault(1,107L).intValue();w.product=m.getOrDefault(2,340L).intValue();w.start=m.getOrDefault(4,0L);}
            if(d.global==20&&m.containsKey(253)&&m.containsKey(3)){
                long t=m.get(253);int hr=m.get(3).intValue();if(t>0&&t<0xffffffffL&&hr>0&&hr<255)w.samples.add(new Sample(t,hr));
            }
            if(d.global==18){w.start=m.getOrDefault(2,w.start);w.end=m.getOrDefault(253,0L);Long kcal=m.get(11);if(kcal!=null&&kcal>=0&&kcal<65535)w.recordedCalories=kcal.intValue();}
        }
        need(!w.samples.isEmpty(),"No valid heart rate samples");w.samples.sort(Comparator.comparingLong(s->s.time));
        long first=w.samples.get(0).time,last=w.samples.get(w.samples.size()-1).time;
        if(w.start<=0||w.start>first||first-w.start>3600)w.start=first;
        if(w.end<last||w.end-last>3600)w.end=last;
        need(w.duration()>0&&w.duration()<=172800,"Invalid activity duration");
        return w;
    }
    static class Profile {
        LocalDate birth; double weight,height,vo2;int resting,max;boolean male=true;
        boolean valid(){return birth!=null&&weight>=25&&weight<=350&&height>=100&&height<=250;}
        int age(Workout w){return Period.between(birth,w.instant().atZone(ZoneId.systemDefault()).toLocalDate()).getYears();}
        Integer calories(Workout w){
            if(w.recordedCalories!=null)return w.recordedCalories;if(!valid())return null;int age=age(w);if(age<18||age>100)return null;
            double rest=(10*weight+6.25*height-5*age+(male?5:-161))/1440.0;
            int base=resting>0?resting:65;
            double low=base+15,high=base+35,total=0;
            for(int i=0;i<w.samples.size();i++){
                Sample s=w.samples.get(i);long next=i+1<w.samples.size()?w.samples.get(i+1).time:w.end;
                long dt=Math.max(0,Math.min(15,Math.min(w.end,next)-Math.max(w.start,s.time)));
                double hr=s.hr;
                double keytel=vo2>0? (male?(-95.7735+.634*hr+.404*vo2+.394*weight+.271*age):(-59.3954+.45*hr+.380*vo2+.103*weight+.274*age))
                    :(male?(-55.0969+.6309*hr+.1988*weight+.2017*age):(-20.4022+.4472*hr-.1263*weight+.074*age));
                double blend=Math.max(0,Math.min(1,(hr-low)/(high-low)));
                double perMin=rest+blend*(Math.max(rest,keytel/4.184)-rest);
                total+=Math.max(0,perMin)*dt/60.0;
            }
            return (int)Math.min(65534,Math.round(total));
        }
    }
    static void put(ByteArrayOutputStream o,long v,int n){for(int i=0;i<n;i++)o.write((int)(v>>(8*i))&255);}
    static long[] f(int id,int size,int type,long value){return new long[]{id,size,type,value};}
    static long[] u32(int id,long v){return f(id,4,0x86,v);}
    static long[] u16(int id,long v){return f(id,2,0x84,v);}
    static long[] u8(int id,long v){return f(id,1,2,v);}
    static long[] en(int id,long v){return f(id,1,0,v);}
    static void def(ByteArrayOutputStream o,int local,int global,long[]... fs){
        o.write(64|local);o.write(0);o.write(0);put(o,global,2);o.write(fs.length);
        for(long[] f:fs){o.write((int)f[0]);o.write((int)f[1]);o.write((int)f[2]);}
    }
    static void row(ByteArrayOutputStream o,int local,long[]... fs){o.write(local);for(long[] f:fs)put(o,f[3],(int)f[1]);}
    static void msg(ByteArrayOutputStream o,int local,int global,long[]... fs){def(o,local,global,fs);row(o,local,fs);}
    static byte[] export(Workout w,int sport,Integer kcal){
        ByteArrayOutputStream o=new ByteArrayOutputStream();long ms=w.duration()*1000;
        msg(o,0,0,en(0,4),u16(1,w.manufacturer),u16(2,w.product),f(3,4,0x8c,w.serial),u32(4,w.start));
        def(o,1,20,u32(253,0),u8(3,0));for(Sample s:w.samples)row(o,1,u32(253,s.time),u8(3,s.hr));
        List<long[]> l=new ArrayList<>(Arrays.asList(u16(254,0),u32(253,w.end),en(0,9),en(1,1),u32(2,w.start),u32(7,ms),u32(8,ms),u8(15,w.avg()),u8(16,w.max()),en(25,sport)));
        if(kcal!=null)l.add(u16(11,kcal));msg(o,2,19,l.toArray(new long[0][]));
        l=new ArrayList<>(Arrays.asList(u16(254,0),u32(253,w.end),en(0,8),en(1,1),u32(2,w.start),en(5,sport),en(6,0),u32(7,ms),u32(8,ms),u8(16,w.avg()),u8(17,w.max()),u8(64,w.min()),u16(25,0),u16(26,1)));
        if(kcal!=null)l.add(u16(11,kcal));msg(o,3,18,l.toArray(new long[0][]));
        msg(o,4,34,u32(253,w.end),u32(0,ms),u16(1,1),en(2,0),en(3,26),en(4,1));
        byte[] data=o.toByteArray();ByteArrayOutputStream b=new ByteArrayOutputStream();
        b.write(14);b.write(32);put(b,2132,2);put(b,data.length,4);b.write(new byte[]{46,70,73,84},0,4);put(b,crc(b.toByteArray(),12),2);
        b.write(data,0,data.length);put(b,crc(b.toByteArray(),b.size()),2);return b.toByteArray();
    }
}
