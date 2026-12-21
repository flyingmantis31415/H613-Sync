package pl.h613sync;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;
import java.time.*;
public class ProtocolTest {
 static void check(boolean b,String m){if(!b)throw new AssertionError(m);}
 static byte[] hex(String s){s=s.replace("-","");byte[] b=new byte[s.length()/2];for(int i=0;i<b.length;i++)b[i]=(byte)Integer.parseInt(s.substring(i*2,i*2+2),16);return b;}
 public static void main(String[] args)throws Exception{
  String log=Files.readString(Path.of(args[0]));byte[] original=Files.readAllBytes(Path.of(args[1]));
  String fileName=Path.of(args[1]).getFileName().toString();
  check(Arrays.equals(Protocol.request("TEST.fit"),hex("BCF1012509100A00000000000000000000000000000000544553542E666974")),"request");
  Matcher m=Pattern.compile("Notification received from 8ce5cc0[56]-[^,]+, value: \\(0x\\) ([0-9A-F-]+)").matcher(log);
  Protocol.Transfer t=new Protocol.Transfer(fileName), missing=new Protocol.Transfer(fileName); byte[] fit=null;int n=0;
  while(m.find()){byte[] b=hex(m.group(1));if(Protocol.header(b,0xf5,0x42)){check(Protocol.names(b).contains(fileName),"list");}else if(Protocol.header(b,0xf5,0x25)){t.metadata(b);missing.metadata(b);}else if(Protocol.header(b,0xf2,0x26)){n++;byte[] got=t.packet(b);if(got!=null)fit=got;if(n!=4)check(missing.packet(b)==null,"missing packet must not yield file");}}
  check(n>1&&Arrays.equals(fit,original),"all packets byte-identical");
  Fit.Workout w=Fit.parse(fit);check(!w.samples.isEmpty()&&w.duration()>0&&w.min()<=w.avg()&&w.avg()<=w.max(),"summary");
  Fit.Profile p=new Fit.Profile();p.birth=LocalDate.of(1990,1,1);p.height=175;p.weight=75;p.resting=60;p.max=185;Integer calories=p.calories(w);check(calories!=null&&calories>0&&calories<10000,"calorie estimate");
  byte[] out=Fit.export(w,0,calories);Fit.Workout w2=Fit.parse(out);check(w2.duration()==w.duration()&&w2.samples.size()==w.samples.size(),"export summary");check(w.recordedCalories==null&&w2.recordedCalories.equals(calories),"calorie field preserved");check(new Fit.Profile().calories(w2).equals(calories),"recorded kcal independent of profile");for(int i=0;i<w.samples.size();i++){check(w.samples.get(i).time==w2.samples.get(i).time&&w.samples.get(i).hr==w2.samples.get(i).hr,"every sample");}
  check(SyncIndex.fingerprint(w).equals(SyncIndex.fingerprint(w2)),"same workout across different FIT metadata");
  check(SyncIndex.legacyDeviceName(fileName,w),"migration name");
  check(SyncIndex.freeName("TEST.fit", java.util.Set.of("TEST.fit")).equals("TEST-2.fit"),"filename collision");
  check(!SyncIndex.association("AA:BB:CC:DD:EE:FF","TEST.fit").equals(SyncIndex.association("AA:BB:CC:DD:EE:00","TEST.fit")),"different device association");
  Fit.Sample first=w2.samples.get(0);w2.samples.set(0,new Fit.Sample(first.time,first.hr+1));check(!SyncIndex.fingerprint(w).equals(SyncIndex.fingerprint(w2)),"distinct sample must not deduplicate");
  byte[] broken=out.clone();broken[100]^=1;boolean bad=false;try{Fit.parse(broken);}catch(java.io.IOException e){bad=true;}check(bad,"CRC reject");
  System.out.println("OK: exact round trip, missing packet rejected, CRC corruption rejected, duplicate fingerprint and source index verified, calorie estimate="+calories);
 }
}
