package pl.h613sync;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.Context;
import android.os.*;
import java.util.*;

final class Ble {
    static UUID uuid(String s){return UUID.fromString(s+"-0a4d-11e9-ab14-d663bd873d93");}
    static final UUID SERVICE=uuid("8ce5cc01"), CTRL=uuid("8ce5cc05"), DATA=uuid("8ce5cc06"), BAT_SERVICE=UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb"), BAT_LEVEL=UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb"), INFO_SERVICE=UUID.fromString("0000180a-0000-1000-8000-00805f9b34fb"), FIRMWARE=UUID.fromString("00002a26-0000-1000-8000-00805f9b34fb"), CCC=UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    interface Listener {
        void status(String s,boolean ready,boolean busy);
        void device(String name,String address);
        void files(List<String> files);
        void file(String name,byte[] bytes);
        void trace(String line);
        void battery(int level);
    }
    final Context ctx;final Listener listener;final Handler h=new Handler(Looper.getMainLooper());final BluetoothAdapter adapter;
    BluetoothGatt gatt;BluetoothGattCharacteristic ctrl,data;BluetoothLeScanner scanner;boolean scanning,ready,busy;int mtusize=23;boolean link=false,negotiating=false;int listAttempts=0;boolean batteryReading=false,batteryTried=false;String idleStatus="";
    final int[] settings=new int[StrapSettings.COUNT];
    String firmware="";boolean firmwareTried=false,firmwareReading=false,settingsTried=false;
    FirmwareIdentity fwIdentity; int fwPage=-1; boolean fwTx,fwRx; java.util.function.Consumer<FirmwareIdentity> fwCallback;
    int configField=-1,configType=StrapSettings.READ,configDesired=-1,configResponse=-1;
    boolean configAll,configTxDone,configReceived;
    Protocol.Transfer transfer;final LinkedHashSet<String> names=new LinkedHashSet<>();int expected;boolean listing;
    Runnable timeout,settle;final ArrayDeque<String> queue=new ArrayDeque<>();
    Ble(Context c,Listener l){ctx=c;listener=l;BluetoothManager m=(BluetoothManager)c.getSystemService(Context.BLUETOOTH_SERVICE);adapter=m==null?null:m.getAdapter();Arrays.fill(settings,-1);}
    void trace(String s){listener.trace(s);}
    void state(String s){trace(s);listener.status(s,ready,busy);}
    static String hex(byte[] b){StringBuilder s=new StringBuilder();for(byte x:b)s.append(String.format(Locale.ROOT,"%02X ",x&255));return s.toString().trim();}
    void setupFail(String reason){disconnect();state(reason);}
    void prepared(){negotiating=false;clearTimeout();ready=true;busy=false;state("Connected to H613 • MTU "+mtusize);h.postDelayed(()->{if(ready&&!busy)readList();},600);}
    void negotiate(){negotiating=true;state("Negotiating MTU…");try{if(!gatt.requestMtu(247)){state("MTU negotiation failed; attempting to read the workout list.");prepared();return;}}catch(Exception e){trace(e.toString());prepared();return;}clearTimeout();timeout=()->{if(negotiating){state("No MTU response; attempting to read the workout list.");prepared();}};h.postDelayed(timeout,4500);}
    void deadline(int ms,String s){clearTimeout();timeout=()->fail(s);h.postDelayed(timeout,ms);}
    void clearTimeout(){if(timeout!=null)h.removeCallbacks(timeout);timeout=null;}
    void fail(String msg){
        if(fwPage>=0){finishFirmwareIdentity(null,msg);return;}
        boolean wasListing=listing,wasConfig=configField>=0;
        if(wasConfig)settings[configField]=-1;
        clearTimeout();if(settle!=null)h.removeCallbacks(settle);
        resetConfig();listing=false;transfer=null;queue.clear();busy=false;state(msg);
        if(wasListing||wasConfig)scheduleBattery();
    }
    void stopScan(){if(scanning&&scanner!=null)try{scanner.stopScan(scanCallback);}catch(Exception ignored){}scanning=false;h.removeCallbacks(stopSearch);}
    final Runnable stopSearch=()->{stopScan();if(gatt==null)state("Scan complete. Select your strap.");};
    final ScanCallback scanCallback=new ScanCallback(){
        @Override public void onScanResult(int type,ScanResult r){h.post(()->{try{
            if(!scanning)return;String n=r.getScanRecord()==null?null:r.getScanRecord().getDeviceName();
            if(n==null)n=r.getDevice().getName();
            if(n!=null&&n.toUpperCase(Locale.ROOT).contains("H613"))listener.device(n,r.getDevice().getAddress());
        }catch(Exception e){fail(e.getMessage());}});}
        @Override public void onScanFailed(int code){h.post(()->{stopScan();state("Scan error: "+code);});}
    };
    void scan(){try{if(adapter==null||!adapter.isEnabled()){state("Turn on Bluetooth.");return;}disconnect();scanner=adapter.getBluetoothLeScanner();if(scanner==null){state("Bluetooth unavailable.");return;}scanning=true;scanner.startScan(scanCallback);state("Searching for H613…");h.postDelayed(stopSearch,12000);}catch(Exception e){fail(e.toString());}}
    void connect(String address){
        disconnect();try{
            if(adapter==null||!adapter.isEnabled()){state("Turn on Bluetooth.");return;}
            busy=true;state("Connecting to "+address+"…");gatt=adapter.getRemoteDevice(address).connectGatt(ctx,false,cb,BluetoothDevice.TRANSPORT_LE);
            if(gatt==null){setupFail("Could not establish a GATT connection.");return;}
            clearTimeout();timeout=()->setupFail("Connection timed out. Wake the strap and try again.");h.postDelayed(timeout,25000);
        }catch(Exception e){fail(e.toString());}
    }
    void disconnect(){java.util.function.Consumer<FirmwareIdentity> oldFw=fwCallback;fwCallback=null;fwPage=-1;fwIdentity=null;stopScan();clearTimeout();if(settle!=null)h.removeCallbacks(settle);BluetoothGatt old=gatt;gatt=null;try{if(old!=null){old.disconnect();old.close();}}catch(Exception ignored){}ready=false;busy=false;link=false;negotiating=false;batteryReading=false;batteryTried=false;firmwareReading=false;firmwareTried=false;settingsTried=false;firmware="";idleStatus="";Arrays.fill(settings,-1);resetConfig();listener.battery(-1);listing=false;transfer=null;queue.clear();ctrl=null;data=null;mtusize=23;state("Disconnected");if(oldFw!=null)oldFw.accept(null);}
    boolean isCurrent(BluetoothGatt g){return g==gatt;}
    void scheduleBattery(){
        if(!ready||busy)return;
        BluetoothGatt g=gatt;
        h.postDelayed(()->{
            if(gatt!=g||!ready||busy)return;
            if(!batteryTried)readBattery();
            else if(!firmwareTried)readFirmware();
            else if(!settingsTried)readSettings();
        },500);
    }
    void readBattery(){
        if(!ready||busy||batteryTried)return;batteryTried=true;
        try{
            BluetoothGattService svc=gatt.getService(BAT_SERVICE);
            BluetoothGattCharacteristic c=svc==null?null:svc.getCharacteristic(BAT_LEVEL);
            if(c==null){trace("Battery Level unavailable");scheduleBattery();return;}
            batteryReading=true;busy=true;state("Reading battery level…");
            if(!gatt.readCharacteristic(c)){finishBattery(-1);return;}
            clearTimeout();timeout=()->{trace("No battery response");finishBattery(-1);};h.postDelayed(timeout,3500);
        }catch(Exception e){trace("Battery: "+e);finishBattery(-1);scheduleBattery();}
    }
    void finishBattery(int level){
        if(!batteryReading)return;batteryReading=false;clearTimeout();busy=false;listener.battery(level);
        state(idleStatus.isEmpty()?"Connected to H613":idleStatus);scheduleBattery();
    }
    void readFirmware(){
        if(!ready||busy||firmwareTried)return;firmwareTried=true;
        try{
            BluetoothGattService svc=gatt.getService(INFO_SERVICE);
            BluetoothGattCharacteristic c=svc==null?null:svc.getCharacteristic(FIRMWARE);
            if(c==null){trace("Firmware Revision unavailable");scheduleBattery();return;}
            firmwareReading=true;busy=true;state("Reading firmware version…");
            if(!gatt.readCharacteristic(c)){finishFirmware("");return;}
            clearTimeout();timeout=()->finishFirmware("");h.postDelayed(timeout,3500);
        }catch(Exception e){trace("Firmware: "+e);finishFirmware("");scheduleBattery();}
    }
    void finishFirmware(String value){
        if(!firmwareReading)return;firmwareReading=false;firmware=value;clearTimeout();busy=false;
        state(idleStatus.isEmpty()?"Connected to H613":idleStatus);scheduleBattery();
    }
    void onInfoRead(BluetoothGatt g,BluetoothGattCharacteristic c,byte[] value,int status){
        byte[] b=value==null?new byte[0]:value.clone();
        h.post(()->{if(!isCurrent(g))return;
            if(batteryReading&&c.getUuid().equals(BAT_LEVEL)){
                int n=status==0&&b.length>=1?(b[0]&255):-1;trace("Battery Level: "+n+" status="+status);
                finishBattery(n>=0&&n<=100?n:-1);
            }else if(firmwareReading&&c.getUuid().equals(FIRMWARE)){
                String v=status==0?new String(b,java.nio.charset.StandardCharsets.UTF_8).replace("\u0000","").trim():"";
                finishFirmware(v);
            }
        });
    }
    void readFirmwareIdentity(java.util.function.Consumer<FirmwareIdentity> callback){
        if(!ready||busy||mtusize<42){callback.accept(null);return;}
        fwIdentity=new FirmwareIdentity();fwPage=0;fwCallback=callback;busy=true;state("Reading firmware device identity…");sendFirmwareIdentity();
    }
    void sendFirmwareIdentity(){
        fwTx=false;fwRx=false;
        deadline(6000,"Firmware identity response timed out.");
        write(FirmwareIdentity.read(FirmwareIdentity.PAGES[fwPage]));
    }
    void firmwareIdentityProgress(){
        if(fwPage<0||!fwTx||!fwRx)return;
        clearTimeout();fwTx=false;fwRx=false;
        BluetoothGatt current=gatt;int page=fwPage;
        h.postDelayed(()->{
            if(!ready||gatt!=current||fwPage!=page)return;
            if(++fwPage<FirmwareIdentity.PAGES.length)sendFirmwareIdentity();
            else finishFirmwareIdentity(fwIdentity.complete()&&!fwIdentity.nodeBoot?fwIdentity:null,"Firmware identity read.");
        },180);
    }
    void finishFirmwareIdentity(FirmwareIdentity result,String message){
        java.util.function.Consumer<FirmwareIdentity> callback=fwCallback;
        fwCallback=null;fwIdentity=null;fwPage=-1;clearTimeout();busy=false;
        state(message);if(callback!=null)callback.accept(result);scheduleBattery();
    }
    void resetConfig(){
        configField=-1;configDesired=-1;configAll=false;configTxDone=false;configReceived=false;configResponse=-1;
    }
    void readSettings(){
        if(!ready||busy)return;settingsTried=true;Arrays.fill(settings,-1);
        configAll=true;configField=0;configDesired=-1;busy=true;state("Reading strap settings…");sendConfig(StrapSettings.READ);
    }
    void setSetting(int field,int value){
        if(!ready||busy||field<0||field>=settings.length||settings[field]<0)return;
        if(field==StrapSettings.MAX_HR||!StrapSettings.valid(field,value))return;
        configAll=false;configField=field;configDesired=value;busy=true;state("Saving strap setting…");sendConfig(StrapSettings.WRITE);
    }
    void sendConfig(int type){
        if(!ready||configField<0)return;
        configType=type;configReceived=false;configTxDone=false;configResponse=-1;
        deadline(5000,configDesired>=0?"Setting not verified. Refresh settings.":"Settings response timed out. Refresh settings.");
        write(type==StrapSettings.READ?StrapSettings.read(configField):StrapSettings.write(configField,configDesired));
    }
    void configProgress(){
        if(configField<0||!configTxDone||!configReceived)return;
        clearTimeout();
        int field=configField,desired=configDesired,type=configType,response=configResponse;
        BluetoothGatt current=gatt;
        // A notification can arrive before Android reports the write completion.
        // Wait for both, then issue the next command with a short inter-command pause.
        configReceived=false;configTxDone=false;
        if(type==StrapSettings.READ)settings[field]=response;
        h.postDelayed(()->{
            if(!ready||gatt!=current||configField!=field||configDesired!=desired||configType!=type)return;
            if(type==StrapSettings.WRITE){
                // An echo is not proof of persistence; always verify by reading.
                sendConfig(StrapSettings.READ);return;
            }
            if(desired>=0){
                boolean match=response==desired;
                resetConfig();busy=false;
                state(match?"Setting saved and verified.":"Setting differs from requested value. Refresh settings.");scheduleBattery();return;
            }
            if(configAll&&field+1<StrapSettings.COUNT){configField++;sendConfig(StrapSettings.READ);}
            else {resetConfig();busy=false;state("Strap settings updated.");scheduleBattery();}
        },150);
    }
    final BluetoothGattCallback cb=new BluetoothGattCallback(){
        @Override public void onConnectionStateChange(BluetoothGatt g,int status,int newState){h.post(()->{if(!isCurrent(g))return;trace("GATT: status="+status+", state="+newState);if(status!=0||newState==BluetoothProfile.STATE_DISCONNECTED){disconnect();state("Disconnected • GATT "+status);return;}if(newState==BluetoothProfile.STATE_CONNECTED){link=true;state("BLE connected. Discovering services…");try{if(!g.discoverServices())setupFail("Could not discover services.");}catch(Exception e){setupFail(e.toString());}}});}
        @Override public void onServicesDiscovered(BluetoothGatt g,int status){h.post(()->{if(!isCurrent(g))return;trace("Services: status="+status+", count="+g.getServices().size());BluetoothGattService s=g.getService(SERVICE);if(status!=0||s==null){setupFail("H613 protocol service not found.");return;}ctrl=s.getCharacteristic(CTRL);data=s.getCharacteristic(DATA);if(ctrl==null||data==null){setupFail("CC05/CC06 transfer channels unavailable.");return;}state("H613 services found. Enabling notifications…");subscribe(ctrl);});}
        @Override public void onMtuChanged(BluetoothGatt g,int mtu,int status){h.post(()->{if(!isCurrent(g))return;trace("MTU: "+mtu+", status="+status);if(status==0)mtusize=mtu;if(negotiating)prepared();});}
        @Override public void onDescriptorWrite(BluetoothGatt g,BluetoothGattDescriptor d,int status){h.post(()->{
            if(!isCurrent(g))return;trace("CCCD "+d.getCharacteristic().getUuid().toString().substring(0,8)+": status="+status);
            if(status!=0){setupFail("Could not enable notifications: "+status);return;}
            if(d.getCharacteristic().getUuid().equals(CTRL))subscribe(data);
            else if(d.getCharacteristic().getUuid().equals(DATA))negotiate();
        });}
        @Override public void onCharacteristicRead(BluetoothGatt g,BluetoothGattCharacteristic c,byte[] value,int status){onInfoRead(g,c,value,status);}
        @Override public void onCharacteristicRead(BluetoothGatt g,BluetoothGattCharacteristic c,int status){if(Build.VERSION.SDK_INT<33)onInfoRead(g,c,c.getValue(),status);}
        @Override public void onCharacteristicWrite(BluetoothGatt g,BluetoothGattCharacteristic c,int status){h.post(()->{if(isCurrent(g)){trace("TX status="+status);if(status!=0)fail("BLE write error: "+status);else if(fwPage>=0&&c.getUuid().equals(CTRL)){fwTx=true;firmwareIdentityProgress();}else if(configField>=0&&c.getUuid().equals(CTRL)){configTxDone=true;configProgress();}}});}
        @Override public void onCharacteristicChanged(BluetoothGatt g,BluetoothGattCharacteristic c,byte[] value){byte[] copy=value.clone();h.post(()->{if(isCurrent(g))receive(c.getUuid(),copy);});}
        @Override public void onCharacteristicChanged(BluetoothGatt g,BluetoothGattCharacteristic c){if(Build.VERSION.SDK_INT<33){byte[] value=c.getValue();if(value!=null){byte[] copy=value.clone();h.post(()->{if(isCurrent(g))receive(c.getUuid(),copy);});}}}
    };
    void subscribe(BluetoothGattCharacteristic c){
        try{trace("Enabling notifications for "+c.getUuid().toString().substring(0,8));BluetoothGattDescriptor d=c.getDescriptor(CCC);if(d==null||!gatt.setCharacteristicNotification(c,true)){setupFail("BLE notifications unavailable.");return;}
            boolean ok;if(Build.VERSION.SDK_INT>=33)ok=gatt.writeDescriptor(d,BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)==0;else{d.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);ok=gatt.writeDescriptor(d);}
            if(!ok)setupFail("Could not configure notifications.");
        }catch(Exception e){fail(e.toString());}
    }
    void write(byte[] command){
        try{trace("TX "+hex(command));if(gatt==null||command.length>mtusize-3){fail("Command exceeds MTU.");return;}
            boolean ok;if(Build.VERSION.SDK_INT>=33)ok=gatt.writeCharacteristic(ctrl,command,BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)==0;
            else{ctrl.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);ctrl.setValue(command);ok=gatt.writeCharacteristic(ctrl);}
            if(!ok)fail("BLE write unavailable. Try again.");
        }catch(Exception e){fail(e.toString());}
    }
    void readList(){if(!ready||busy)return;busy=true;listing=true;names.clear();expected=-1;listAttempts=0;listRequest();}
    void listRequest(){listAttempts++;state("Reading workout list ("+listAttempts+"/2)…");clearTimeout();timeout=()->{if(!listing)return;if(listAttempts<2)listRequest();else fail("The strap did not respond to the list request.");};h.postDelayed(timeout,6500);write(Protocol.list());}
    void finishList(){if(!listing)return;listing=false;busy=false;clearTimeout();idleStatus=names.isEmpty()&&expected==0?"Strap storage: no saved workouts.":names.size()+" files on strap"+(expected>names.size()?" • incomplete list":"");state(idleStatus);listener.files(new ArrayList<>(names));scheduleBattery();}
    void download(Collection<String> files){if(!ready||busy||files.isEmpty())return;queue.addAll(files);busy=true;next();}
    void next(){if(!ready)return;if(queue.isEmpty()){busy=false;idleStatus="Download complete.";state(idleStatus);scheduleBattery();return;}transfer=new Protocol.Transfer(queue.remove());state("Downloading "+transfer.name+"…");deadline(20000,"No file data received. Reconnect and try again.");write(Protocol.request(transfer.name));}
    void receive(UUID id,byte[] b){
        try{
            if(id.equals(CTRL)&&fwPage>=0){
                int page=FirmwareIdentity.PAGES[fwPage];
                if(fwIdentity.accept(page,b)){fwRx=true;trace("Firmware identity response page "+page+" received.");firmwareIdentityProgress();}
                return;
            }
            if(id.equals(CTRL))trace("RX "+hex(b));
            if(id.equals(CTRL)&&configField>=0){
                int v=StrapSettings.response(b,configType,configField);
                if(v>=0){configResponse=v;configReceived=true;configProgress();}
                return;
            }
            if(id.equals(CTRL)&&listing&&Protocol.header(b,0xf5,0x42)){
                Fit.need(b.length>=9,"Truncated list response");expected=(int)Fit.le(b,5,2);names.addAll(Protocol.names(b));trace("List: reported="+expected+", received="+names.size());if(settle!=null)h.removeCallbacks(settle);
                settle=this::finishList;h.postDelayed(settle,names.size()>=expected?300:2500);return;
            }
            if(transfer==null)return;
            if(id.equals(CTRL)&&Protocol.header(b,0xf5,0x25)){transfer.metadata(b);deadline(15000,"Not all packets were received.");return;}
            if(id.equals(DATA)&&Protocol.header(b,0xf2,0x26)){
                trace("RX DATA packet "+(b.length>=8?Fit.le(b,4,2):0)+" ("+b.length+" B)");byte[] full=transfer.packet(b);state("Downloading "+transfer.name+" • "+transfer.bytes+" / "+transfer.length+" B");
                if(full!=null){clearTimeout();String name=transfer.name;transfer=null;listener.file(name,full);
                    // No acknowledgement or delete is sent. Give the device time to finish.
                    h.postDelayed(()->{if(ready&&busy&&transfer==null)next();},1600);
                }else deadline(15000,"Transfer interrupted — file was not saved.");
            }
        }catch(Exception e){fail("Error: "+e.getMessage());}
    }
}
