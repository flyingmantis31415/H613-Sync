package pl.h613sync;
import org.json.*;
public final class FirmwareApiTest{
    static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    public static void main(String[] args)throws Exception{
        FirmwareIdentity i=new FirmwareIdentity();i.manufacturer=107;i.product=340;i.config=129;i.hardware=1;i.nodeId=60;i.nodeVersion="0.105";i.nodeAddress=60;i.productVersion="0.501";i.serial="TEST-001";
        FirmwareApi.Offer good=new FirmwareApi.Offer(new JSONObject().put("is_upgrade",1).put("new_version","0.502").put("policy",3));
        check(FirmwareApi.canDownload(i,good),"regular newer version");
        FirmwareApi.Offer restricted=new FirmwareApi.Offer(new JSONObject().put("is_upgrade",1).put("new_version","0.502").put("need_code",1).put("policy",3));
        check(!FirmwareApi.canDownload(i,restricted),"restricted version blocked");
        FirmwareApi.Offer older=new FirmwareApi.Offer(new JSONObject().put("is_upgrade",1).put("new_version","0.499").put("policy",3));
        check(!FirmwareApi.canDownload(i,older),"rollback blocked");
        FirmwareApi.Offer current=new FirmwareApi.Offer(new JSONObject().put("is_upgrade",0));
        check(!FirmwareApi.canDownload(i,current),"no update");
        boolean rejected=false;try{FirmwareApi.httpsUrl("http://example.com/firmware.bin");}catch(Exception e){rejected=true;}check(rejected,"HTTP rejected");
        rejected=false;try{FirmwareApi.httpsUrl("https://user:pass@example.com/firmware.bin");}catch(Exception e){rejected=true;}check(rejected,"embedded URL credentials rejected");
        JSONObject node=new JSONObject().put("node_fw_url","https://example.com/firmware.bin").put("node_fw_size",4).put("node_fw_md5","d41d8cd98f00b204e9800998ecf8427e").put("node_fw_name","test.bin");
        check(new FirmwareApi.Package(node).size==4,"metadata");
        FirmwareApi.Package pkg=new FirmwareApi.Package(node.put("ota_method","SRAP").put("node_fw_format",2).put("node_addr",60));
        check(pkg.diagnostic().contains("OTA method: SRAP")&&pkg.diagnostic().contains("Node address: 60"),"OTA metadata");
        check(!pkg.diagnostic().contains("https://")&&!i.diagnostic().contains(i.serial),"diagnostic excludes sensitive identifiers");
        check(new FirmwareApi.Package(node.put("ota_method","https://secret.example")).otaMethod.equals("unknown"),"sanitize method");
        rejected=false;try{new FirmwareApi.Package(node.put("node_fw_md5","bad"));}catch(Exception e){rejected=true;}check(rejected,"invalid checksum rejected");
        check(FirmwareApi.md5("test").equals("098f6bcd4621d373cade4e832627b4f6"),"digest");
        System.out.println("OK: version eligibility, restricted/rollback rejection, HTTPS URL and package metadata validation");
    }
}
