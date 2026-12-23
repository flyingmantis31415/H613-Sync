package pl.h613sync;

import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;

/** Optional, unofficial OneLapFit interoperability. No login or requests without user action. */
final class FirmwareApi {
    static final String BASE="https://api-fitness.rfsvr.com";
    // Public shared mobile-client identifier documented by just-nobody/onelap-fit-export.
    // Not a personal credential or an independent developer API key.
    private static final String CLIENT_KEY="6b14dcd729a8234487734f50c6335995";
    static final String LOGIN="/api/v1/app/login", CHECK="/api/bike_direct/v1/firmware/checkVersion", PACKAGE="/api/app/v1/spu/version";
    static final int MAX_PACKAGE=32*1024*1024;
    private static final String deviceId=UUID.randomUUID().toString();
    private static final SecureRandom rng=new SecureRandom();
    static final class Session {
        final String token,uid,region;
        Session(String t,String u,String r){token=t;uid=u;region=r;}
    }
    static final class ApiError extends IOException {
        final int code;
        ApiError(int code){super(code==401||code==403?"Authorization rejected. Sign in again or use the official app.":"Manufacturer server rejected the request (code "+code+").");this.code=code;}
    }
    static final class Offer {
        final String version,notes;final boolean available,restricted;
        Offer(JSONObject d)throws Exception{
            if(!d.has("is_upgrade"))throw new IOException("Unrecognized firmware response.");
            int state=d.getInt("is_upgrade");
            if(state!=0&&state!=1)throw new IOException("Unrecognized firmware status.");
            available=state==1;version=d.optString("new_version","");notes=d.optString("notes","");
            int policy=d.optInt("policy",0),type=d.optInt("new_version_type",0);
            restricted=d.optBoolean("need_code",false)||d.optInt("need_code",0)!=0||(policy!=0&&policy!=3)||(type!=0&&type!=3);
            if(available&&!version.matches("[0-9]+(?:\\.[0-9]+){1,3}"))throw new IOException("Invalid firmware version.");
        }
    }
    static String digest(String algorithm,byte[] data)throws Exception{
        byte[] hash=MessageDigest.getInstance(algorithm).digest(data);
        StringBuilder s=new StringBuilder();for(byte b:hash)s.append(String.format(Locale.ROOT,"%02x",b&255));return s.toString();
    }
    static String md5(String s)throws Exception{return digest("MD5",s.getBytes(StandardCharsets.UTF_8));}
    static String signature(String path,String nonce,String timestamp)throws Exception{
        return md5(path+"?nonce="+nonce+"&timestamp="+timestamp+"&key="+CLIENT_KEY);
    }
    static byte[] bounded(InputStream in,int max)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(out.size()+n>max)throw new IOException("Response exceeds size limit.");out.write(b,0,n);}return out.toByteArray();
    }
    static JSONObject post(String path,JSONObject body,Session s)throws Exception{
        if(!LOGIN.equals(path)&&!CHECK.equals(path)&&!PACKAGE.equals(path))throw new IOException("Unexpected endpoint.");
        HttpsURLConnection c=(HttpsURLConnection)new URL(BASE+path).openConnection();
        c.setInstanceFollowRedirects(false);c.setConnectTimeout(15000);c.setReadTimeout(20000);
        c.setRequestMethod("POST");c.setDoOutput(true);c.setUseCaches(false);
        byte[] rand=new byte[6];rng.nextBytes(rand);
        String nonce=Base64.getEncoder().encodeToString(rand),ts=Long.toString(System.currentTimeMillis()/1000);
        c.setRequestProperty("Content-Type","application/json");
        c.setRequestProperty("Accept","application/json");
        c.setRequestProperty("User-Agent","H613Sync/0.1.7");
        c.setRequestProperty("app-name","onelapfit");c.setRequestProperty("app-version","1.9.4");c.setRequestProperty("version","1.9.4");
        c.setRequestProperty("platform","44");c.setRequestProperty("deviceid",deviceId);
        c.setRequestProperty("language","en");c.setRequestProperty("app-language","en");c.setRequestProperty("timezone","UTC");
        c.setRequestProperty("userid",s==null?"0":s.uid);c.setRequestProperty("onelap-region",s==null?"1":s.region);
        c.setRequestProperty("nonce",nonce);c.setRequestProperty("timestamp",ts);c.setRequestProperty("sign",signature(path,nonce,ts));
        if(s!=null)c.setRequestProperty("authorization",s.token);
        try{
            try(OutputStream out=c.getOutputStream()){out.write(body.toString().getBytes(StandardCharsets.UTF_8));}
            int status=c.getResponseCode();if(status!=200)throw new ApiError(status);
            JSONObject root;try(InputStream in=c.getInputStream()){root=new JSONObject(new String(bounded(in,1024*1024),StandardCharsets.UTF_8));}
            int code=root.optInt("code",-1);if(code!=200)throw new ApiError(code);
            JSONObject d=root.optJSONObject("data");if(d==null)throw new IOException("Unrecognized manufacturer response.");
            return d;
        }finally{c.disconnect();}
    }
    static Session login(String email,String password)throws Exception{
        JSONObject d=post(LOGIN,new JSONObject().put("account",email).put("password",md5(password)),null);
        String token=d.optString("token",""),uid=d.getJSONObject("userinfo").optString("uid",""),region=d.optString("region","1");
        if(token.isEmpty()||uid.isEmpty())throw new IOException("Login response did not contain a session.");
        return new Session(token,uid,region);
    }
    static JSONObject identity(FirmwareIdentity i)throws Exception{
        if(!i.complete())throw new IOException("Device identity is incomplete.");
        return new JSONObject().put("manufacture_id",i.manufacturer).put("spu_id",i.product).put("spu_config_code",i.config)
            .put("spu_version",i.productVersion).put("SN",i.serial);
    }
    static Offer check(Session s,FirmwareIdentity i)throws Exception{
        return new Offer(post(CHECK,identity(i).put("spu_hw_version",i.hardware),s));
    }
    static final class Package {
        final String url,name,hash,otaMethod,nodeVersion;final long size;
        final int nodeId,nodeAddress,nodeFormat,nodeRegion;final boolean boot;
        Package(JSONObject node)throws Exception{
            url=node.getString("node_fw_url");hash=node.getString("node_fw_md5").trim().toLowerCase(Locale.ROOT);size=node.getLong("node_fw_size");
            String n=node.optString("node_fw_name","firmware.bin");
            name=n.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,100}")?n:"firmware.bin";
            if(size<=0||size>MAX_PACKAGE||!hash.matches("[a-f0-9]{32}"))throw new IOException("Package metadata is incomplete or invalid.");
            httpsUrl(url);
            // These are protocol-selection fields from the package response, not an authorization to flash.
            otaMethod=safeMetadata(node.optString("ota_method",""));
            nodeVersion=safeMetadata(node.optString("node_fw_version",""));
            nodeId=node.optInt("node_id",-1);nodeAddress=node.optInt("node_addr",-1);
            nodeFormat=node.optInt("node_fw_format",-1);nodeRegion=node.optInt("node_fw_region",-1);
            boot=node.optBoolean("boot",false);
        }
        static String safeMetadata(String value){
            return value.matches("[A-Za-z0-9._-]{1,48}")?value:"unknown";
        }
        String diagnostic(){
            return "Package: "+name+"\nSize: "+size+" bytes\nOTA method: "+otaMethod+"\nNode version: "+nodeVersion
                +"\nNode ID: "+nodeId+"\nNode address: "+nodeAddress+"\nNode format: "+nodeFormat+"\nNode region: "+nodeRegion+"\nBoot flag: "+boot;

        }
    }
    static boolean canDownload(FirmwareIdentity i,Offer offer){
        if(i==null||offer==null||!i.complete()||!offer.available||offer.restricted)return false;
        try{return new java.math.BigDecimal(offer.version).compareTo(new java.math.BigDecimal(i.productVersion))>0;}
        catch(NumberFormatException e){return false;}
    }
    static List<Package> packages(Session s,FirmwareIdentity i,Offer offer)throws Exception{
        if(!canDownload(i,offer))throw new IOException("No unrestricted newer firmware update is available.");
        JSONObject node=new JSONObject().put("node_addr",i.nodeAddress).put("node_id",i.nodeId).put("node_fw_version",i.nodeVersion);
        JSONObject d=post(PACKAGE,identity(i).put("nodes",new JSONArray().put(node)).put("new_version",offer.version).put("code",""),s);
        JSONArray nodes=d.getJSONArray("nodes");
        if(nodes.length()<1||nodes.length()>8)throw new IOException("Unexpected firmware package count.");
        ArrayList<Package> files=new ArrayList<>();
        HashSet<String> names=new HashSet<>();
        for(int n=0;n<nodes.length();n++){Package p=new Package(nodes.getJSONObject(n));if(!names.add(p.name))throw new IOException("Duplicate package name.");files.add(p);}
        return files;
    }
    static URL httpsUrl(String raw)throws Exception{
        URL u=new URL(raw);
        if(!"https".equalsIgnoreCase(u.getProtocol())||u.getHost().isEmpty()||u.getUserInfo()!=null)throw new IOException("Only HTTPS firmware URLs without credentials are supported.");
        return u;
    }
    static byte[] download(Package p)throws Exception{
        URL u=httpsUrl(p.url);
        for(int redirects=0;redirects<=4;redirects++){
            HttpsURLConnection c=(HttpsURLConnection)u.openConnection();
            c.setInstanceFollowRedirects(false);c.setConnectTimeout(15000);c.setReadTimeout(30000);c.setUseCaches(false);
            // Never forward the account token or other API credentials to the CDN.
            try{
                int status=c.getResponseCode();
                if(status>=300&&status<400){String location=c.getHeaderField("Location");if(location==null)throw new IOException("Invalid download redirect.");u=httpsUrl(new URL(u,location).toString());continue;}
                if(status!=200)throw new IOException("Firmware download failed (HTTP "+status+").");
                long length=c.getContentLengthLong();if(length>=0&&length!=p.size)throw new IOException("Unexpected firmware size.");
                byte[] b;try(InputStream in=c.getInputStream()){b=bounded(in,(int)p.size);}
                if(b.length!=p.size||!digest("MD5",b).equals(p.hash))throw new IOException("Firmware checksum or length mismatch.");
                return b;
            }finally{c.disconnect();}
        }
        throw new IOException("Too many download redirects.");
    }
}
