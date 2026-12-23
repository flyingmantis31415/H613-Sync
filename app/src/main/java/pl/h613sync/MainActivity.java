package pl.h613sync;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.content.res.ColorStateList;
import android.graphics.drawable.RippleDrawable;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.file.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

public final class MainActivity extends Activity implements Ble.Listener {
    static final int BG=0xfff6f8f8,INK=0xff172c30,SECOND=0xff52686d,TEAL=0xff006a72,WHITE=0xffffffff,CONTAINER=0xffd0ecee,OUTLINE=0xffd9e3e3,NAV=0xffeef3f3,DISABLED=0xffe6ecec;
    static final int PAGE_PAD=16,CARD_PAD=16,SECTION_GAP=16,ROW_GAP=8,ACTION_HEIGHT=48;
    static final int PERM=13,SAVE=21,OPEN=22;
    final LinkedHashMap<String,String> devices=new LinkedHashMap<>();
    final ArrayList<String> remote=new ArrayList<>();
    final LinkedHashMap<String,Fit.Workout> local=new LinkedHashMap<>();
    Ble ble; TextView statusView; LinearLayout root,body,tabs,deviceList,workoutsList,actions;
    ScrollView scroll;
    // Keep Device controls alive while BLE operations update their values.
    TextView deviceBattery,deviceWorkouts,deviceFirmware,deviceAddress,deviceSettingsStatus;
    Button deviceRefresh,deviceRefreshSettings,deviceConnection,deviceScan,deviceEnterAddress;
    ProgressBar deviceProgress;
    final TextView[] deviceSettingStates=new TextView[StrapSettings.COUNT];
    final TextView[] deviceSettings=new TextView[StrapSettings.COUNT];
    final String[] deviceSettingNames=new String[StrapSettings.COUNT];
    final String[] deviceSettingUnits=new String[StrapSettings.COUNT];
    boolean updatingDeviceSettings;
    TextView storageSummary;
    LinearLayout remoteList;
    Button workoutRefresh,workoutDownloadAll;
    final Map<String,LinearLayout> remoteCards=new LinkedHashMap<>(),localCards=new LinkedHashMap<>(),discoveredCards=new LinkedHashMap<>();
    final Map<String,Button> remoteButtons=new HashMap<>(),localDeleteButtons=new HashMap<>();
    final Map<String,String> localCardSignatures=new HashMap<>(),remoteCardSignatures=new HashMap<>();
    final Map<String,TextView> discoveredNames=new HashMap<>();
    final Map<String,Button> discoveredButtons=new HashMap<>();
    TextView discoveryTitle,discoverySubtitle;
    View emptyLocal,emptyDiscovered;
    int badgeStyle=-1;
    int renderedPage=-1,renderGeneration;
    final ScrollPosition[] pageScroll=new ScrollPosition[3];
    ScrollPosition pendingRestore;
    TextView fwInstalledView,fwAvailableView,fwIdentityView,fwStatusView,fwAccountView;
    ProgressBar fwProgress;
    Button fwMainButton,fwDownloadButton,fwSignOutButton,fwDetailsButton,fwReadButton;
    static final class ScrollPosition {
        final String anchor;final int offset,y;
        ScrollPosition(String anchor,int offset,int y){this.anchor=anchor;this.offset=offset;this.y=y;}
    }
    String status="Connect your strap to retrieve workouts."; boolean ready,busy,listKnown; int page=0;
    TextView badge; final ArrayDeque<String> traces=new ArrayDeque<>();
    byte[] pendingExport; String pendingName,pendingExportKey; Fit.Profile profile;
    String activeAddress="";boolean foreground=false,manualDisconnected=false,openingDocument=false;int batteryLevel=-1;
    FirmwareApi.Session fwSession; FirmwareApi.Offer fwOffer; FirmwareIdentity fwInfo;
    boolean fwWorking=false,fwDestroyed=false;
    String fwStatus="Sign in to check manufacturer updates.";
    String fwDiagnostic="",fwPackageReport="";
    final java.util.concurrent.ExecutorService fwExecutor=java.util.concurrent.Executors.newSingleThreadExecutor();
    final Map<String,String> fingerprints=new HashMap<>();
    static final String[] SPORTS={"Workout","Judo","Running","Cycling","Swimming","Walking","Strength training","Boxing"};static final int[] SPORT_IDS={0,0,1,2,5,11,10,47};
    android.content.SharedPreferences prefs;
    final DateTimeFormatter timeFmt=DateTimeFormatter.ofPattern("dd.MM.yyyy  HH:mm:ss").withZone(ZoneId.systemDefault());
    final DateTimeFormatter nameFmt=DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss").withZone(ZoneId.systemDefault());

    @Override public void onCreate(Bundle b){super.onCreate(b);prefs=getSharedPreferences("profile",MODE_PRIVATE);profile=loadProfile();ble=new Ble(this,this);loadLocal();migrateSyncIndex();render();}
    boolean hasPermissions(){return checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN)==PackageManager.PERMISSION_GRANTED&&checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)==PackageManager.PERMISSION_GRANTED;}
    boolean autoConnect(){return prefs.getBoolean("auto_connect",true);}
    boolean autoDownload(){return prefs.getBoolean("auto_download",true);}
    @Override protected void onStart(){super.onStart();foreground=true;if(!openingDocument&&autoConnect()&&!manualDisconnected&&!ready&&!busy&&hasPermissions()){
        String last=prefs.getString("last_address","");if(android.bluetooth.BluetoothAdapter.checkBluetoothAddress(last)){trace("Automatically connecting to the last strap");connect(last);}
    }}
    @Override protected void onStop(){foreground=false;if(ble!=null&&(!ble.ready||!ble.busy))ble.disconnect();if(!openingDocument)manualDisconnected=false;super.onStop();}
    void disconnectManually(){manualDisconnected=true;ble.disconnect();}
    String defaultSport(){return englishSport(prefs.getString("default_sport","Workout"));}
    static String englishSport(String value){
        // Compatibility with activity labels stored by versions 0.1.0–0.1.3.
        String[] legacy={"Trening","Judo","Bieganie","Rower","Pływanie","Marsz","Trening siłowy","Boks"};
        int index=Arrays.asList(legacy).indexOf(value);
        return index>=0?SPORTS[index]:(Arrays.asList(SPORTS).contains(value)?value:SPORTS[0]);
    }
    boolean alreadyFetched(String name){if(activeAddress.isEmpty())return false;String key=prefs.getString(SyncIndex.association(activeAddress,name),"");return local.containsKey(key);}
    boolean deletedLocally(String name){
        return !activeAddress.isEmpty()&&SyncIndex.DELETED.equals(prefs.getString(SyncIndex.association(activeAddress,name),""));
    }
    ArrayList<String> remaining(){ArrayList<String> remain=new ArrayList<>();for(String n:remote)if(!alreadyFetched(n)&&!deletedLocally(n))remain.add(n);return remain;}
    void migrateSyncIndex(){if(prefs.getBoolean("sync_index_v1",false))return;String last=prefs.getString("last_address","");android.content.SharedPreferences.Editor e=prefs.edit();if(!last.isEmpty())for(Map.Entry<String,Fit.Workout> w:local.entrySet())if(SyncIndex.legacyDeviceName(w.getKey(),w.getValue()))e.putString(SyncIndex.association(last,w.getKey()),w.getKey());e.putBoolean("sync_index_v1",true).apply();}
    int dp(float x){return (int)(getResources().getDisplayMetrics().density*x+.5f);}
    LinearLayout vertical(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
    LinearLayout horizontal(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    GradientDrawable bg(int color,int radius){GradientDrawable b=new GradientDrawable();b.setColor(color);b.setCornerRadius(dp(radius));return b;}
    TextView label(String t,int size,int color,boolean bold){
        TextView v=new TextView(this);v.setText(t);v.setTextSize(size);v.setTextColor(color);
        v.setIncludeFontPadding(false);v.setLineSpacing(dp(2),1f);
        if(bold)v.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        return v;
    }
    void gap(LinearLayout l,int n){View v=new View(this);l.addView(v,new LinearLayout.LayoutParams(1,dp(n)));}
    void pad(View v,int n){v.setPadding(dp(n),dp(n),dp(n),dp(n));}
    void anchor(View v,String id){v.setTag("section:"+id);}
    LinearLayout card(LinearLayout parent){
        LinearLayout c=vertical();GradientDrawable shape=bg(WHITE,20);shape.setStroke(dp(1),OUTLINE);c.setBackground(shape);pad(c,CARD_PAD);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(12);parent.addView(c,p);return c;
    }
    void rule(LinearLayout parent){
        View line=new View(this);line.setBackgroundColor(OUTLINE);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(1));lp.topMargin=dp(4);lp.bottomMargin=dp(4);parent.addView(line,lp);
    }
    RippleDrawable clickable(int color,int radius){return new RippleDrawable(ColorStateList.valueOf(0x22006a72),bg(color,radius),bg(WHITE,radius));}
    Button btn(String t,boolean primary,Runnable action){
        Button b=new Button(this);b.setAllCaps(false);b.setText(t);b.setTextSize(15);b.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        b.setTextColor(new ColorStateList(new int[][]{new int[]{-android.R.attr.state_enabled},new int[]{}},new int[]{0xff78888b,primary?WHITE:TEAL}));
        b.setBackground(new android.graphics.drawable.StateListDrawable(){{
           addState(new int[]{-android.R.attr.state_enabled},bg(DISABLED,24));addState(new int[]{},clickable(primary?TEAL:0xffe5f0f0,24));
        }});b.setStateListAnimator(null);b.setMinHeight(dp(ACTION_HEIGHT));b.setMinimumHeight(0);b.setPadding(dp(13),dp(8),dp(13),dp(8));
        b.setGravity(Gravity.CENTER);b.setOnClickListener(v->action.run());return b;
    }
    void addAction(LinearLayout l,Button b){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(ROW_GAP);l.addView(b,p);
    }
    void addBtn(LinearLayout l,String t,boolean primary,Runnable r){addAction(l,btn(t,primary,r));}
    void actionPair(LinearLayout parent,Button first,Button second){
        // Stack on narrow screens and at large system font sizes.
        if(getResources().getConfiguration().screenWidthDp<360||getResources().getConfiguration().fontScale>1.15f){addAction(parent,first);addAction(parent,second);return;}
        LinearLayout row=horizontal();row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams a=new LinearLayout.LayoutParams(0,-2,1);a.rightMargin=dp(ROW_GAP);
        row.addView(first,a);row.addView(second,new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(ROW_GAP);parent.addView(row,lp);
    }
    void header(String text){
        TextView t=label(text,16,INK,true);t.setPadding(dp(4),dp(6),0,dp(10));anchor(t,text);body.addView(t);
    }
    String badgeText(){return ready?"Connected":busy?(ble!=null&&ble.link?"Setting up…":"Connecting…"):ble!=null&&ble.scanning?"Scanning…":"Disconnected";}
    void updateBadge(){if(badge!=null){setDeviceText(badge,badgeText());int style=ready?2:busy||(ble!=null&&ble.scanning)?1:0;if(style!=badgeStyle){badgeStyle=style;badge.setTextColor(style==2?0xff075b34:style==1?0xff795500:SECOND);badge.setBackground(bg(style==2?0xffd8f3e2:style==1?0xffffedc5:0xffe6ebeb,20));}}}
    class NavIcon extends View {
        final int type,color;final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        NavIcon(int type,int color){super(MainActivity.this);this.type=type;this.color=color;}
        @Override protected void onDraw(Canvas c){super.onDraw(c);c.save();c.scale(getWidth()/24f,getHeight()/24f);p.setColor(color);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.8f);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);Path path=new Path();
            if(type==0){path.moveTo(2,12);path.lineTo(6,12);path.lineTo(9,5);path.lineTo(14,19);path.lineTo(17,12);path.lineTo(22,12);c.drawPath(path,p);}
            else if(type==1){path.moveTo(6,5);path.lineTo(18,19);path.lineTo(12,23);path.lineTo(12,1);path.lineTo(18,5);path.lineTo(6,19);c.drawPath(path,p);}
            else{c.drawCircle(12,7,4,p);c.drawRoundRect(4,14,20,22,6,6,p);}c.restore();}
    }
    void initShell(){
        root=vertical();root.setBackgroundColor(BG);setContentView(root);
        LinearLayout top=vertical();top.setPadding(dp(20),dp(16),dp(20),dp(12));
        LinearLayout heading=horizontal();TextView name=label("H613 Sync",24,INK,true);heading.addView(name,new LinearLayout.LayoutParams(0,-2,1));
        badge=label("",12,SECOND,true);badge.setPadding(dp(12),dp(8),dp(12),dp(8));badge.setGravity(Gravity.CENTER);reserveWidth(badge,"Disconnected","Connecting…","Setting up…","Scanning…","Connected");heading.addView(badge);top.addView(heading);
        statusView=label(status,13,SECOND,false);statusView.setPadding(0,dp(8),0,0);
        // Keep the header height constant as BLE events change. The full message remains in diagnostics.
        reserveStatusLines(statusView);
        top.addView(statusView);root.addView(top);
        scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        body=vertical();body.setPadding(dp(PAGE_PAD),dp(8),dp(PAGE_PAD),dp(SECTION_GAP));
        // Prevent automatic focus on freshly rebuilt controls from moving the viewport.
        body.setFocusableInTouchMode(true);body.setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS);
        scroll.addView(body,new ScrollView.LayoutParams(-1,-2));root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        View divider=new View(this);divider.setBackgroundColor(OUTLINE);root.addView(divider,new LinearLayout.LayoutParams(-1,dp(1)));
        tabs=horizontal();tabs.setGravity(Gravity.CENTER);tabs.setPadding(dp(8),dp(7),dp(8),dp(8));tabs.setBackgroundColor(NAV);root.addView(tabs);
    }
    void updateNav(){
        tabs.removeAllViews();String[] names={"Workouts","Device","Profile"};
        for(int i=0;i<names.length;i++){int j=i;boolean active=page==i;
            LinearLayout item=vertical();item.setGravity(Gravity.CENTER);item.setBackground(clickable(NAV,16));item.setContentDescription(names[i]);item.setSelected(active);item.setClickable(true);
            item.setOnClickListener(v->{if(page!=j){page=j;render();}});
            LinearLayout pill=horizontal();pill.setGravity(Gravity.CENTER);pill.setBackground(bg(active?CONTAINER:NAV,18));
            pill.addView(new NavIcon(i,active?TEAL:SECOND),new LinearLayout.LayoutParams(dp(23),dp(23)));
            item.addView(pill,new LinearLayout.LayoutParams(dp(64),dp(32)));
            TextView title=label(names[i],12,active?TEAL:SECOND,active);title.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams titleParams=new LinearLayout.LayoutParams(-1,-2);titleParams.topMargin=dp(5);item.addView(title,titleParams);
            item.setMinimumHeight(dp(60));tabs.addView(item,new LinearLayout.LayoutParams(0,-2,1));
        }
    }
    void collectAnchors(ViewGroup parent,int base,Map<String,Integer> positions){
        for(int i=0;i<parent.getChildCount();i++){
            View child=parent.getChildAt(i);
            if(child.getVisibility()==View.GONE)continue;
            int y=base+child.getTop();
            Object tag=child.getTag();
            if(tag instanceof String&&((String)tag).startsWith("section:"))positions.put((String)tag,y);
            if(child instanceof LinearLayout)collectAnchors((LinearLayout)child,y,positions);
        }
    }
    ScrollPosition captureScroll(){
        if(pendingRestore!=null)return pendingRestore;
        int y=scroll.getScrollY();String key=null;int offset=0,nearest=-1;
        Map<String,Integer> positions=new LinkedHashMap<>();
        collectAnchors(body,0,positions);
        for(Map.Entry<String,Integer> e:positions.entrySet()){
            int top=e.getValue();
            if(top<=y&&top>=nearest){key=e.getKey();nearest=top;offset=y-top;}
        }
        return new ScrollPosition(key,offset,y);
    }
    void restoreScroll(ScrollPosition pos){
        final int generation=++renderGeneration;pendingRestore=pos;
        // Restore after measuring the new content, before the next frame becomes visible.
        ViewTreeObserver observer=scroll.getViewTreeObserver();
        observer.addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener(){
            @Override public boolean onPreDraw(){
                if(scroll.getViewTreeObserver().isAlive())scroll.getViewTreeObserver().removeOnPreDrawListener(this);
                if(generation!=renderGeneration)return true;
                int y=pos.y;
                if(pos.anchor!=null){
                    Map<String,Integer> positions=new LinkedHashMap<>();
                    collectAnchors(body,0,positions);
                    Integer top=positions.get(pos.anchor);if(top!=null)y=top+pos.offset;
                }
                scroll.scrollTo(0,Math.max(0,y));pendingRestore=null;return true;
            }
        });
    }
    void render(){
        if(root==null)initShell();
        boolean pageChanged=renderedPage!=page;
        if(renderedPage>=0)pageScroll[renderedPage]=captureScroll();
        ScrollPosition pos=pageScroll[page];if(pos==null)pos=new ScrollPosition(null,0,0);
        if(pageChanged){renderedPage=page;updateNav();}
        // Keep the same ScrollView and navigation shell for all state changes.
        deviceList=null;workoutsList=null;actions=null;fwInstalledView=null;
        deviceBattery=null;deviceWorkouts=null;deviceFirmware=null;deviceAddress=null;deviceSettingsStatus=null;
        deviceRefresh=null;deviceRefreshSettings=null;deviceConnection=null;deviceScan=null;deviceEnterAddress=null;deviceProgress=null;Arrays.fill(deviceSettings,null);Arrays.fill(deviceSettingStates,null);
        storageSummary=null;remoteList=null;workoutRefresh=null;workoutDownloadAll=null;
        remoteCards.clear();remoteButtons.clear();remoteCardSignatures.clear();localCards.clear();localDeleteButtons.clear();localCardSignatures.clear();
        discoveredCards.clear();discoveredNames.clear();discoveredButtons.clear();discoveryTitle=null;discoverySubtitle=null;emptyLocal=null;emptyDiscovered=null;
        body.removeAllViews();body.requestFocus();
        updateBadge();statusView.setText(status);
        if(page==0)training();else if(page==1)devicePage();else profilePage();
        restoreScroll(pos);
    }
    void training(){
        LinearLayout c=card(body);anchor(c,"strap-storage");c.addView(label("Strap storage",18,INK,true));gap(c,6);
        storageSummary=label("",14,SECOND,false);reserveStatusLines(storageSummary);c.addView(storageSummary);
        actions=vertical();c.addView(actions);
        workoutRefresh=btn("Connect strap",true,()->{
            if(ready){if(deviceActionsAvailable())ble.readList();return;}
            page=1;render();if(!busy&&!ble.scanning){String last=prefs.getString("last_address","");if(!last.isEmpty())connect(last);else scan();}
        });addAction(actions,workoutRefresh);
        workoutDownloadAll=btn("Download all",true,()->{if(deviceActionsAvailable()&&listKnown)ble.download(remaining());});addAction(actions,workoutDownloadAll);
        remoteList=vertical();body.addView(remoteList);
        header("Saved workouts");workoutsList=vertical();body.addView(workoutsList);drawLocal();
        addBtn(body,"Open FIT file",false,this::openFit);
        updateTraining();
    }
    boolean canDeleteLocal(){return !busy&&(!ready||ble.settingsTried);}
    void updateTraining(){
        if(page!=0||storageSummary==null)return;
        setDeviceText(storageSummary,!ready?"Connect the H613 to download workouts":!listKnown?(busy?"Waiting for the workout list…":"Workout list not retrieved yet"):remote.isEmpty()?"No files reported by the strap.":remote.size()+" on strap • "+remaining().size()+" new");
        setDeviceText(workoutRefresh,ready?"Refresh list":busy||ble.scanning?"View connection":"Connect strap");
        boolean available=deviceActionsAvailable();
        workoutRefresh.setEnabled(!ready||available);
        ArrayList<String> remain=remaining();
        setDeviceText(workoutDownloadAll,listKnown?"Download all ("+remain.size()+")":"Download all");
        workoutDownloadAll.setEnabled(available&&listKnown&&!remain.isEmpty());
        LinkedHashSet<String> wanted=new LinkedHashSet<>();
        if(ready)for(String n:remote)if(!alreadyFetched(n))wanted.add(n);
        ScrollPosition pos=remoteList.isLaidOut()&&!remoteCards.keySet().equals(wanted)?captureScroll():null;
        updateRemoteCards(available&&listKnown);
        if(pos!=null)restoreScroll(pos);
        for(Button remove:localDeleteButtons.values()){
            boolean enabled=canDeleteLocal();
            if(remove.isEnabled()!=enabled){remove.setEnabled(enabled);remove.setTextColor(enabled?0xffa12622:0xff78888b);}
        }
    }
    void updateRemoteCards(boolean enabled){
        LinkedHashSet<String> wanted=new LinkedHashSet<>();
        if(ready)for(String n:remote)if(!alreadyFetched(n))wanted.add(n);
        for(String n:new ArrayList<>(remoteCards.keySet()))if(!wanted.contains(n)){
            remoteList.removeView(remoteCards.remove(n));remoteButtons.remove(n);remoteCardSignatures.remove(n);
        }
        int index=0;
        for(String n:wanted){
            boolean deleted=deletedLocally(n);
            String signature=Boolean.toString(deleted);
            LinearLayout row=remoteCards.get(n);
            if(row==null||!signature.equals(remoteCardSignatures.get(n))){
                if(row!=null)remoteList.removeView(row);
                row=card(remoteList);anchor(row,"remote:"+n);row.addView(label(n,16,INK,true));gap(row,5);
                row.addView(label(deleted?"On strap • removed from phone":"On strap • ready to download",13,SECOND,false));
                Button download=btn(deleted?"Download again":"Download",true,()->{
                    if(deviceActionsAvailable()&&listKnown&&remote.contains(n)&&!alreadyFetched(n))ble.download(Collections.singleton(n));
                });addAction(row,download);remoteCards.put(n,row);remoteButtons.put(n,download);remoteCardSignatures.put(n,signature);
            }
            placeCard(remoteList,row,index++);
            remoteButtons.get(n).setEnabled(enabled);
        }
    }
    void placeCard(LinearLayout parent,View child,int index){
        if(parent.indexOfChild(child)==index)return;
        ViewGroup.LayoutParams lp=child.getLayoutParams();parent.removeView(child);parent.addView(child,index,lp);
    }
    void drawLocal(){
        if(workoutsList==null||page!=0)return;
        for(String key:new ArrayList<>(localCards.keySet()))if(!local.containsKey(key)){
            workoutsList.removeView(localCards.remove(key));localDeleteButtons.remove(key);localCardSignatures.remove(key);
        }
        if(local.isEmpty()){
            if(emptyLocal==null){LinearLayout c=card(workoutsList);c.addView(label("No workouts downloaded yet.",14,SECOND,false));emptyLocal=c;}return;
        }
        if(emptyLocal!=null){workoutsList.removeView(emptyLocal);emptyLocal=null;}
        ArrayList<Map.Entry<String,Fit.Workout>> items=new ArrayList<>(local.entrySet());items.sort((a,b)->Long.compare(b.getValue().start,a.getValue().start));
        int index=0;
        for(Map.Entry<String,Fit.Workout> e:items){
            String key=e.getKey();Fit.Workout w=e.getValue();String sport=englishSport(prefs.getString("sport_"+key,defaultSport()));
            boolean exported=prefs.getLong("exported_"+key,0)>0;
            String signature=sport+"|"+exported;
            LinearLayout c=localCards.get(key);
            if(c==null||!signature.equals(localCardSignatures.get(key))){
                if(c!=null)workoutsList.removeView(c);
                c=card(workoutsList);anchor(c,"local:"+key);c.addView(label(sport,18,INK,true));gap(c,5);c.addView(label(timeFmt.format(w.instant())+"  •  "+duration(w.duration()),14,SECOND,false));gap(c,12);
                LinearLayout row=horizontal();metric(row,"MIN",w.min()+"","bpm");metric(row,"AVG",w.avg()+"","bpm");metric(row,"MAX",w.max()+"","bpm");c.addView(row);gap(c,8);
                Integer cal=profile.calories(w);c.addView(label(cal==null?"Calories: complete your profile":(w.recordedCalories!=null?"Calories from file: ":"Estimated energy: ")+cal+" kcal",14,SECOND,false));gap(c,6);c.addView(label(w.samples.size()+" samples saved • CRC OK",12,SECOND,false));
                gap(c,6);c.addView(label(exported?"✓ FIT exported":"FIT not exported",13,exported?TEAL:SECOND,true));
                gap(c,4);addBtn(c,"Export FIT",true,()->exportDialog(key,w));
                actionPair(c,btn("Heart rate chart",false,()->showChart(w)),btn("Save original",false,()->{try{save(Files.readAllBytes(new File(rawDir(),key).toPath()),key);}catch(Exception ex){toast(ex.getMessage());}}));
                Button remove=btn("Delete from phone",false,()->confirmDeleteWorkout(key,w));
                boolean enabled=canDeleteLocal();remove.setEnabled(enabled);remove.setTextColor(enabled?0xffa12622:0xff78888b);addAction(c,remove);
                localCards.put(key,c);localDeleteButtons.put(key,remove);localCardSignatures.put(key,signature);
            }
            placeCard(workoutsList,c,index++);
        }
    }
    void refreshWorkouts(){
        if(page!=0||workoutsList==null)return;
        ScrollPosition pos=captureScroll();
        drawLocal();updateTraining();
        restoreScroll(pos);
    }
    void confirmDeleteWorkout(String key,Fit.Workout w){
        if(!canDeleteLocal()||!local.containsKey(key))return;
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Delete workout?")
            .setMessage(timeFmt.format(w.instant())+"\n\nThis removes the copy from this app. The strap and any exported FIT files are not changed. You can manually download it again if it is still on the strap.")
            .setNegativeButton("Cancel",null)
            .setPositiveButton("Delete",(d,v)->deleteWorkout(key)).create();
        dialog.show();dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(0xffa12622);
    }
    void deleteWorkout(String key){
        if(!canDeleteLocal()||!local.containsKey(key)||!Protocol.safeName(key))return;
        try{
            Files.deleteIfExists(new File(rawDir(),key).toPath());
            local.remove(key);
            fingerprints.entrySet().removeIf(x->key.equals(x.getValue()));
            // Keep a per-strap marker so auto-sync does not immediately restore a deleted file.
            android.content.SharedPreferences.Editor e=prefs.edit();
            for(Map.Entry<String,?> entry:prefs.getAll().entrySet()){
                if(entry.getKey().startsWith("synced_")&&key.equals(entry.getValue()))
                    e.putString(entry.getKey(),SyncIndex.DELETED);
            }
            e.remove("sport_"+key).remove("exported_"+key).apply();
            trace("Deleted local workout: "+key);
            toast("Workout deleted from phone");
            if(page==0)refreshWorkouts();
        }catch(IOException ex){toast("Could not delete: "+ex.getMessage());}
    }
    TextView metric(LinearLayout row,String name,String value,String unit){LinearLayout v=vertical();v.addView(label(name,11,SECOND,true));gap(v,5);TextView number=label(value,25,INK,true);v.addView(number);gap(v,3);v.addView(label(unit,12,SECOND,false));row.addView(v,new LinearLayout.LayoutParams(0,-2,1));return number;}
    static String duration(long sec){return String.format(Locale.ROOT,"%02d:%02d:%02d",sec/3600,(sec/60)%60,sec%60);}
    // During initial sync, brief idle gaps between BLE reads must not unlock controls.
    boolean deviceActionsAvailable(){return ready&&!busy&&ble.settingsTried;}
    void reserveLines(TextView view,int count){view.setMinLines(count);view.setMaxLines(count);view.setEllipsize(android.text.TextUtils.TruncateAt.END);}
    void reserveStatusLines(TextView view){float scale=getResources().getConfiguration().fontScale;reserveLines(view,scale>1.5f?4:scale>1.15f?3:2);}
    void reserveWidth(TextView view,String... samples){float max=0;for(String sample:samples)max=Math.max(max,view.getPaint().measureText(sample));view.setMinimumWidth((int)Math.ceil(max)+view.getPaddingLeft()+view.getPaddingRight());}
    void keepSlot(View v,boolean show){int next=show?View.VISIBLE:View.INVISIBLE;if(v.getVisibility()!=next)v.setVisibility(next);}
    void updateDevice(){
        if(page!=1||deviceBattery==null)return;
        String last=prefs.getString("last_address","");
        setDeviceText(deviceAddress,(ready||busy)&&!activeAddress.isEmpty()?activeAddress:!last.isEmpty()?last:"No strap selected");
        setDeviceText(deviceBattery,ready&&batteryLevel>=0?batteryLevel+"%":"—");
        // Retain the last reported count while refreshing, then replace it with the result.
        if(!ready||listKnown)setDeviceText(deviceWorkouts,ready&&listKnown?String.valueOf(remote.size()):"—");
        setDeviceText(deviceFirmware,"Firmware: "+(ready&&!ble.firmware.isEmpty()?ble.firmware:"—"));
        boolean available=deviceActionsAvailable();
        setDeviceText(deviceConnection,ready?"Disconnect":busy?"Cancel connection":"Connect last strap");
        deviceConnection.setEnabled(ready||busy||!last.isEmpty());
        setDeviceText(deviceScan,ble.scanning?"Stop scan":"Scan for devices");
        deviceScan.setEnabled(!ready&&!busy);
        deviceEnterAddress.setEnabled(!ready&&!busy);
        keepSlot(deviceProgress,busy||ble.scanning);
        deviceRefresh.setEnabled(available);
        deviceRefreshSettings.setEnabled(available);
        boolean unknown=false;for(int value:ble.settings)if(value<0)unknown=true;
        setDeviceText(deviceSettingsStatus,!ready?"Connect your strap to read settings.":ble.configAll?"Reading strap settings…":!ble.settingsTried?"Waiting for device settings…":unknown?"Some settings are unavailable.":"Settings read from strap.");
        updatingDeviceSettings=true;
        try{
            for(int field=0;field<deviceSettings.length;field++){
                TextView control=deviceSettings[field];
                if(control==null)continue;
                if(!ready||!ble.configAll){
                    int value=ready?ble.settings[field]:-1;
                    if(control instanceof Switch){
                        Switch sw=(Switch)control;
                        setDeviceText(deviceSettingStates[field],value<0?(ready&&ble.settingsTried?"Unavailable":"Not read"):value==1?"On":"Off");
                        if(sw.isChecked()!=(value==1))sw.setChecked(value==1);
                    }else{
                        String text=value<0?(control instanceof Button?"—":ready&&ble.settingsTried?"Unavailable":"—"):(field==StrapSettings.SLEEP?value/60:value)+" "+deviceSettingUnits[field];
                        setDeviceText(control,text);
                    }
                }
                if(control instanceof Switch||control instanceof Button)
                    control.setEnabled(available&&ble.settings[field]>=0);
            }
        }finally{updatingDeviceSettings=false;}
        updateDiscoveryStatus();
    }
    void setDeviceText(TextView view,String value){if(!value.contentEquals(view.getText()))view.setText(value);}
    void devicePage(){
        LinearLayout c=card(body);anchor(c,"device-connection");c.addView(label("Magene H613",20,INK,true));gap(c,8);
        deviceAddress=label("No strap selected",13,SECOND,false);reserveLines(deviceAddress,1);c.addView(deviceAddress);gap(c,8);
        LinearLayout row=horizontal();
        deviceBattery=metric(row,"BATTERY","—","charge");
        deviceWorkouts=metric(row,"WORKOUTS","—","on strap");
        c.addView(row);gap(c,8);
        deviceFirmware=label("Firmware: —",12,SECOND,false);reserveLines(deviceFirmware,1);c.addView(deviceFirmware);gap(c,8);
        deviceProgress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);deviceProgress.setIndeterminate(true);c.addView(deviceProgress,new LinearLayout.LayoutParams(-1,dp(8)));keepSlot(deviceProgress,false);
        deviceConnection=btn("Connect last strap",true,()->{if(ready||busy)disconnectManually();else{String last=prefs.getString("last_address","");if(!last.isEmpty())connect(last);}});addAction(c,deviceConnection);
        deviceScan=btn("Scan for devices",false,()->{if(ble.scanning){ble.stopScan();ble.state("Scan stopped.");}else if(!ready&&!busy)scan();});addAction(c,deviceScan);
        deviceEnterAddress=btn("Enter Bluetooth address",false,()->{EditText e=new EditText(this);e.setSingleLine(true);e.setHint("AA:BB:CC:DD:EE:FF");e.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);new AlertDialog.Builder(this).setTitle("Strap address").setView(e).setNegativeButton("Cancel",null).setPositiveButton("Connect",(d,v)->{String a=e.getText().toString().trim().toUpperCase(Locale.ROOT);if(android.bluetooth.BluetoothAdapter.checkBluetoothAddress(a)&&!ready&&!busy)connect(a);else if(!android.bluetooth.BluetoothAdapter.checkBluetoothAddress(a))toast("Invalid address.");}).show();});addAction(c,deviceEnterAddress);
        deviceRefresh=btn("Refresh workouts",false,()->{if(deviceActionsAvailable())ble.readList();});addAction(c,deviceRefresh);
        header("Discovered devices");deviceList=card(body);anchor(deviceList,"discovered-devices");drawDevices();
        header("Strap settings");LinearLayout settingsCard=card(body);anchor(settingsCard,"strap-settings");
        deviceSettingsStatus=label("",13,SECOND,false);reserveStatusLines(deviceSettingsStatus);settingsCard.addView(deviceSettingsStatus);gap(settingsCard,4);
        settingSwitch(settingsCard,"Offline recording",StrapSettings.OFFLINE);rule(settingsCard);
        settingSwitch(settingsCard,"Heart rate zone indicator",StrapSettings.LED);rule(settingsCard);
        settingSwitch(settingsCard,"Heart rate alert",StrapSettings.ALERT);rule(settingsCard);
        settingValue(settingsCard,"Alert threshold",StrapSettings.ALERT_BPM,"bpm",true);rule(settingsCard);
        settingValue(settingsCard,"Maximum heart rate",StrapSettings.MAX_HR,"bpm",false);rule(settingsCard);
        settingValue(settingsCard,"Auto-sleep delay",StrapSettings.SLEEP,"min",true);
        deviceRefreshSettings=btn("Refresh settings",false,()->{if(deviceActionsAvailable())ble.readSettings();});gap(settingsCard,4);addAction(settingsCard,deviceRefreshSettings);
        // Firmware update UI is intentionally disabled until OTA installation is verified.
        header("Sync");LinearLayout sync=card(body);anchor(sync,"sync-settings");
        Switch connectSwitch=new Switch(this);connectSwitch.setText("Auto-connect");connectSwitch.setTextColor(INK);connectSwitch.setChecked(autoConnect());connectSwitch.setOnCheckedChangeListener((v,on)->prefs.edit().putBoolean("auto_connect",on).apply());connectSwitch.setMinHeight(dp(52));sync.addView(connectSwitch);rule(sync);
        Switch downloadSwitch=new Switch(this);downloadSwitch.setText("Auto-download new workouts");downloadSwitch.setTextColor(INK);downloadSwitch.setChecked(autoDownload());downloadSwitch.setOnCheckedChangeListener((v,on)->{prefs.edit().putBoolean("auto_download",on).apply();if(on&&ready&&!busy&&listKnown)ble.download(remaining());});downloadSwitch.setMinHeight(dp(52));sync.addView(downloadSwitch);
        gap(sync,8);sync.addView(label("The app disconnects the strap when it moves to the background, unless a transfer is in progress.",12,SECOND,false));
        header("Diagnostics");LinearLayout log=card(body);anchor(log,"diagnostics");log.addView(label("Bluetooth log",17,INK,true));gap(log,6);log.addView(label("Commands, responses and connection events.",13,SECOND,false));actionPair(log,btn("View log",false,this::showLog),btn("Copy log",false,this::copyLog));
        updateDevice();
    }
    void firmwareCard(){
        header("Firmware");LinearLayout c=card(body);
        fwAccountView=label("",13,SECOND,true);c.addView(fwAccountView);gap(c,12);
        LinearLayout versions=horizontal();versions.setGravity(Gravity.TOP);
        LinearLayout installed=vertical(),available=vertical();
        installed.addView(label("Installed version",12,SECOND,false));gap(installed,6);
        fwInstalledView=label("",22,INK,true);fwInstalledView.setMinLines(1);fwInstalledView.setMaxLines(1);fwInstalledView.setEllipsize(android.text.TextUtils.TruncateAt.END);installed.addView(fwInstalledView);
        available.addView(label("Available version",12,SECOND,false));gap(available,6);
        fwAvailableView=label("",22,INK,true);fwAvailableView.setMinLines(1);fwAvailableView.setMaxLines(1);fwAvailableView.setEllipsize(android.text.TextUtils.TruncateAt.END);available.addView(fwAvailableView);
        versions.addView(installed,new LinearLayout.LayoutParams(0,-2,1));
        versions.addView(available,new LinearLayout.LayoutParams(0,-2,1));c.addView(versions);
        gap(c,10);fwIdentityView=label("",12,SECOND,false);fwIdentityView.setMinLines(2);fwIdentityView.setMaxLines(2);fwIdentityView.setEllipsize(android.text.TextUtils.TruncateAt.END);c.addView(fwIdentityView);
        gap(c,8);rule(c);gap(c,8);
        fwStatusView=label("",14,INK,false);fwStatusView.setMinLines(3);fwStatusView.setMaxLines(3);fwStatusView.setEllipsize(android.text.TextUtils.TruncateAt.END);c.addView(fwStatusView);
        fwProgress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        fwProgress.setIndeterminate(true);
        LinearLayout.LayoutParams progressParams=new LinearLayout.LayoutParams(-1,dp(6));progressParams.topMargin=dp(8);progressParams.bottomMargin=dp(4);c.addView(fwProgress,progressParams);
        fwMainButton=btn("Check for updates",true,()->{if(fwSession==null)firmwareLogin();else checkFirmware();});addAction(c,fwMainButton);
        fwReadButton=btn("Read device info",false,this::readFirmwareDiagnostics);addAction(c,fwReadButton);
        fwDownloadButton=btn("Download firmware",false,this::downloadFirmware);addAction(c,fwDownloadButton);
        fwDetailsButton=btn("Details",false,this::showFirmwareDetails);
        fwSignOutButton=btn("Sign out",false,()->{fwSession=null;fwInfo=null;fwOffer=null;fwStatus="Signed out.";updateFirmwareUI();});
        actionPair(c,fwDetailsButton,fwSignOutButton);
        gap(c,12);c.addView(label("Only firmware actions use the internet. Firmware installation is not supported yet.",12,SECOND,false));
        updateFirmwareUI();
    }
    void updateFirmwareUI(){
        if(page!=1||fwInstalledView==null)return;
        fwAccountView.setText(fwSession==null?"OneLapFit • Signed out":"OneLapFit • Signed in");
        fwAccountView.setTextColor(fwSession==null?SECOND:TEAL);
        fwInstalledView.setText(ready&&!ble.firmware.isEmpty()?ble.firmware:"—");
        fwAvailableView.setText(fwOffer!=null&&!fwOffer.version.isEmpty()?fwOffer.version:"—");
        fwIdentityView.setText(fwInfo!=null?"Product "+fwInfo.productVersion+"  •  Node "+fwInfo.nodeVersion:"Product / node version not checked");
        // Release notes are available in Details, not appended to the inline status.
        fwStatusView.setText(fwStatus);
        fwProgress.setVisibility(fwWorking?View.VISIBLE:View.INVISIBLE);
        fwMainButton.setText(fwWorking?"Please wait…":fwSession==null?"Sign in":"Check for updates");
        fwMainButton.setEnabled(!fwWorking&&(fwSession==null||(ready&&!busy)));
        fwDownloadButton.setEnabled(FirmwareApi.canDownload(fwInfo,fwOffer)&&ready&&!busy&&!fwWorking);
        fwSignOutButton.setEnabled(fwSession!=null&&!fwWorking);
        fwDetailsButton.setEnabled(true);
        fwReadButton.setEnabled(ready&&!busy&&!fwWorking);
    }
    void showFirmwareDetails(){
        String details=fwStatus;
        if(fwOffer!=null&&!fwOffer.notes.isEmpty())details+="\n\n"+fwOffer.notes.substring(0,Math.min(fwOffer.notes.length(),2000));
        String report="H613 Sync 0.1.7 — firmware diagnostics\n"+(fwDiagnostic.isEmpty()?"Device identity not read.":fwDiagnostic)
            +(fwPackageReport.isEmpty()?"\n\nNo package metadata collected.":"\n\n"+fwPackageReport);
        details+="\n\n"+report+"\n\nAccount passwords and sessions are not stored. No firmware is written to the strap.";
        new AlertDialog.Builder(this).setTitle("Firmware details").setMessage(details)
            .setNeutralButton("Copy diagnostics",(d,v)->{
                android.content.ClipboardManager c=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
                c.setPrimaryClip(ClipData.newPlainText("H613 firmware diagnostics",report));toast("Firmware diagnostics copied");
            }).setPositiveButton("Close",null).show();
    }
    void recordFirmwareDiagnostics(FirmwareIdentity identity){
        fwDiagnostic=identity.diagnostic()+"\nBattery: "+(batteryLevel>=0?batteryLevel+"%":"unknown")+"\nMTU: "+ble.mtusize;
    }
    void readFirmwareDiagnostics(){
        if(!ready||busy||fwWorking)return;
        fwInfo=null;fwOffer=null;fwDiagnostic="";fwPackageReport="";fwWorking=true;
        fwStatus="Reading firmware identity…";updateFirmwareUI();
        android.bluetooth.BluetoothGatt checkingGatt=ble.gatt;
        ble.readFirmwareIdentity(identity->{
            if(fwDestroyed)return;
            fwWorking=false;
            if(identity==null||!ready||ble.gatt!=checkingGatt){fwStatus="Firmware identity unavailable. Reconnect and try again.";}
            else{fwInfo=identity;recordFirmwareDiagnostics(identity);fwStatus="Device info read. Open Details to copy diagnostics.";}
            updateFirmwareUI();
        });
    }
    interface FirmwareWork<T>{T run()throws Exception;}
    <T> void firmwareTask(String message,FirmwareWork<T> task,java.util.function.Consumer<T> success){
        fwWorking=true;fwStatus=message;updateFirmwareUI();
        fwExecutor.execute(()->{
            try{
                T result=task.run();runOnUiThread(()->{
                    if(fwDestroyed)return;fwWorking=false;success.accept(result);updateFirmwareUI();
                });
            }catch(Exception e){
                runOnUiThread(()->{
                    if(fwDestroyed)return;fwWorking=false;
                    if(e instanceof FirmwareApi.ApiError&&(((FirmwareApi.ApiError)e).code==401||((FirmwareApi.ApiError)e).code==403)){
                        fwSession=null;fwOffer=null;fwInfo=null;
                    }
                    // Do not log account credentials, raw server responses or firmware URLs.
                    fwStatus=e instanceof FirmwareApi.ApiError?e.getMessage():"Firmware operation failed ("+e.getClass().getSimpleName()+").";
                    if(e instanceof IOException&&!(e instanceof java.net.SocketException)&&!(e instanceof java.net.UnknownHostException)&&!(e instanceof javax.net.ssl.SSLException)&&!(e instanceof java.net.SocketTimeoutException)&&e.getMessage()!=null&&!e.getMessage().contains("http"))fwStatus=e.getMessage();
                    trace("Firmware operation failed: "+e.getClass().getSimpleName());updateFirmwareUI();
                });
            }
        });
    }
    void firmwareLogin(){
        if(fwWorking)return;
        LinearLayout form=vertical();form.setPadding(dp(24),dp(12),dp(24),dp(8));
        form.addView(label("Use only your own international OneLapFit account. Credentials are sent over HTTPS directly to its server. The manufacturer's legacy login protocol uses an MD5 password representation.",13,SECOND,false));
        EditText account=new EditText(this);account.setHint("Email");account.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);account.setSingleLine(true);gap(form,14);form.addView(account);
        EditText password=new EditText(this);password.setHint("Password");password.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);password.setSingleLine(true);password.setSaveEnabled(false);gap(form,8);form.addView(password);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Sign in to OneLapFit").setView(form).setNegativeButton("Cancel",(d,w)->password.setText("")).setPositiveButton("Sign in",null).create();
        dialog.show();dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.setOnDismissListener(d->password.setText(""));
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String email=account.getText().toString().trim(),pass=password.getText().toString();
            if(email.isEmpty()||pass.isEmpty()){password.setError("Enter email and password.");return;}
            dialog.dismiss();
            firmwareTask("Signing in…",()->FirmwareApi.login(email,pass),result->{fwSession=result;fwStatus="Signed in. Connect the strap to check for updates.";});
        });
    }
    void checkFirmware(){
        if(fwWorking||fwSession==null||!ready||busy)return;
        new AlertDialog.Builder(this).setTitle("Check for updates?")
            .setMessage("Read firmware identity from your strap and send its product, hardware and serial identifiers to the OneLapFit server. No firmware will be installed.")
            .setNegativeButton("Cancel",null).setPositiveButton("Check",(d,w)->{
                if(fwSession==null||!ready||busy||fwWorking)return;
                fwInfo=null;fwOffer=null;fwDiagnostic="";fwPackageReport="";fwWorking=true;fwStatus="Reading firmware identity…";updateFirmwareUI();
                FirmwareApi.Session session=fwSession;android.bluetooth.BluetoothGatt checkingGatt=ble.gatt;
                ble.readFirmwareIdentity(identity->{
                    if(fwDestroyed)return;
                    if(identity==null){fwWorking=false;fwStatus="Firmware identity unavailable. Reconnect and try again.";updateFirmwareUI();return;}
                    recordFirmwareDiagnostics(identity);
                    firmwareTask("Checking manufacturer's server…",()->FirmwareApi.check(session,identity),offer->{
                        if(!ready||fwSession!=session||ble.gatt!=checkingGatt){fwStatus="Strap disconnected. Check again.";return;}
                        fwInfo=identity;fwOffer=offer;
                        fwStatus=offer.available?(FirmwareApi.canDownload(identity,offer)?"Firmware update offered.":"Restricted, older or unrecognized firmware offered. Download disabled."):"Manufacturer reports no update.";
                        
                    });
                });
            }).show();
    }
    void downloadFirmware(){
        if(fwWorking||fwSession==null||fwInfo==null||fwOffer==null||!ready||busy||!FirmwareApi.canDownload(fwInfo,fwOffer))return;
        FirmwareApi.Session session=fwSession;FirmwareIdentity identity=fwInfo;FirmwareApi.Offer offer=fwOffer;
        new AlertDialog.Builder(this).setTitle("Download firmware?")
            .setMessage("Download the package offered for this strap, verify its declared size and MD5 checksum, then save it to your phone. Nothing is written to the strap.")
            .setNegativeButton("Cancel",null).setPositiveButton("Download",(d,w)->{
                if(fwWorking||!ready||busy||fwInfo!=identity||fwOffer!=offer||fwSession!=session)return;
                firmwareTask("Downloading and verifying firmware…",()->{
                    final java.util.List<FirmwareApi.Package> packs=FirmwareApi.packages(session,identity,offer);
                    long total=0;for(FirmwareApi.Package p:packs){total+=p.size;if(total>FirmwareApi.MAX_PACKAGE)throw new IOException("Combined firmware package exceeds size limit.");}
                    StringBuilder report=new StringBuilder("Offered version: "+offer.version);
                    for(FirmwareApi.Package p:packs)report.append("\n\n").append(p.diagnostic());
                    if(packs.size()==1)return new Object[]{FirmwareApi.download(packs.get(0)),packs.get(0).name,report.toString()};
                    ByteArrayOutputStream out=new ByteArrayOutputStream();
                    try(java.util.zip.ZipOutputStream zip=new java.util.zip.ZipOutputStream(out)){
                        for(FirmwareApi.Package p:packs){zip.putNextEntry(new java.util.zip.ZipEntry(p.name));zip.write(FirmwareApi.download(p));zip.closeEntry();}
                    }
                    return new Object[]{out.toByteArray(),"H613-firmware-"+offer.version+".zip",report.toString()};
                },result->{
                    fwPackageReport=(String)result[2];
                    fwStatus="Package checksum verified. Choose where to save. Not installed.";
                    save((byte[])result[0],(String)result[1]);
                });
            }).show();
    }
    void settingSwitch(LinearLayout card,String name,int field){
        Switch control=new Switch(this);control.setText(name);control.setTextColor(SECOND);
        control.setMinHeight(dp(48));control.setChecked(ble.settings[field]==1);control.setEnabled(false);control.setSwitchPadding(dp(12));
        deviceSettings[field]=control;deviceSettingNames[field]=name;
        control.setOnCheckedChangeListener((v,on)->{
            if(updatingDeviceSettings)return;
            // Keep the switch on its last verified value until a read-back succeeds.
            updatingDeviceSettings=true;
            try{control.setChecked(ble.settings[field]==1);}finally{updatingDeviceSettings=false;}
            if(!deviceActionsAvailable()||ble.settings[field]<0)return;
            if(field==StrapSettings.OFFLINE&&!on){
                android.bluetooth.BluetoothGatt current=ble.gatt;
                new AlertDialog.Builder(this).setTitle("Disable offline recording?")
                    .setMessage("New activities will not be recorded when the strap is offline.")
                    .setNegativeButton("Cancel",null)
                    .setPositiveButton("Disable",(d,w)->{
                        if(ble.gatt==current&&deviceActionsAvailable()&&ble.settings[field]==1)ble.setSetting(field,0);
                    }).show();
            }else ble.setSetting(field,on?1:0);
        });
        card.addView(control);
        TextView state=label("Not read",12,SECOND,false);reserveLines(state,1);deviceSettingStates[field]=state;card.addView(state);gap(card,4);
    }
    void settingValue(LinearLayout card,String name,int field,String unit,boolean editable){
        LinearLayout row=horizontal();row.setMinimumHeight(dp(52));
        TextView title=label(name,15,INK,false);row.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        deviceSettingNames[field]=name;deviceSettingUnits[field]=unit;
        if(editable){
            Button change=btn("—",false,()->editSetting(name,field,unit));change.setEnabled(false);
            reserveWidth(change,field==StrapSettings.SLEEP?"255 min":"220 bpm","—");deviceSettings[field]=change;row.addView(change,new LinearLayout.LayoutParams(-2,-2));
        }else{
            TextView value=label("—",14,SECOND,false);reserveWidth(value,"Unavailable","220 bpm");value.setGravity(Gravity.END);deviceSettings[field]=value;row.addView(value);
        }
        card.addView(row);
    }
    void editSetting(String name,int field,String unit){
        if(!deviceActionsAvailable()||ble.settings[field]<0)return;
        android.bluetooth.BluetoothGatt current=ble.gatt;boolean sleep=field==StrapSettings.SLEEP;EditText input=new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);input.setSingleLine(true);input.setText(String.valueOf(sleep?ble.settings[field]/60:ble.settings[field]));
        LinearLayout content=vertical();pad(content,16);content.addView(label(sleep?"1–255 minutes":"65–220 bpm",14,SECOND,false));content.addView(input);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(name+" ("+unit+")").setView(content)
            .setNegativeButton("Cancel",null).setPositiveButton("Save",null).create();
        dialog.show();dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            try{
                int value=Integer.parseInt(input.getText().toString().trim());
                if(sleep&&(value<1||value>255))throw new IllegalArgumentException();if(sleep)value*=60;
                if(!StrapSettings.valid(field,value))throw new IllegalArgumentException();
                if(ble.gatt!=current||!deviceActionsAvailable()){dialog.dismiss();return;}
                dialog.dismiss();ble.setSetting(field,value);
            }catch(IllegalArgumentException ex){input.setError("Enter a value in the displayed range.");}
        });
    }
    LinearLayout discoveryRow(TextView name,TextView address,Button action){
        LinearLayout row=vertical();row.setMinimumHeight(dp(72));row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(0,dp(8),0,dp(8));
        LinearLayout info=vertical();reserveLines(name,1);reserveLines(address,1);info.addView(name);gap(info,4);info.addView(address);
        reserveWidth(action,"Connect","Connected","Connecting…");
        if(getResources().getConfiguration().screenWidthDp<360||getResources().getConfiguration().fontScale>1.15f){row.addView(info);addAction(row,action);}
        else{LinearLayout line=horizontal();line.addView(info,new LinearLayout.LayoutParams(0,-2,1));LinearLayout.LayoutParams ap=new LinearLayout.LayoutParams(-2,-2);ap.leftMargin=dp(8);line.addView(action,ap);row.addView(line);}
        return row;
    }
    void updateDiscoveryStatus(){
        if(discoveryTitle!=null){setDeviceText(discoveryTitle,ble.scanning?"Searching…":"No devices found");setDeviceText(discoverySubtitle,ble.scanning?"Waiting for nearby straps":ready?"Disconnect to scan again":"Scan for your strap");}
        for(Map.Entry<String,Button> e:discoveredButtons.entrySet()){
            boolean selected=e.getKey().equals(activeAddress);Button b=e.getValue();
            setDeviceText(b,selected&&ready?"Connected":selected&&busy?"Connecting…":"Connect");b.setEnabled(!ready&&!busy);
        }
    }
    void drawDevices(){
        if(deviceList==null||page!=1)return;
        boolean change=!discoveredCards.keySet().equals(devices.keySet())||devices.isEmpty()&&emptyDiscovered==null;
        ScrollPosition pos=change&&deviceList.isLaidOut()?captureScroll():null;
        for(String a:new ArrayList<>(discoveredCards.keySet()))if(!devices.containsKey(a)){
            deviceList.removeView(discoveredCards.remove(a));discoveredNames.remove(a);discoveredButtons.remove(a);
        }
        if(devices.isEmpty()){
            if(emptyDiscovered==null){discoveryTitle=label("No devices found",15,INK,true);discoverySubtitle=label("Scan for your strap",13,SECOND,false);Button placeholder=btn("Connect",true,()->{});keepSlot(placeholder,false);emptyDiscovered=discoveryRow(discoveryTitle,discoverySubtitle,placeholder);deviceList.addView(emptyDiscovered);}
        }else{
            if(emptyDiscovered!=null){deviceList.removeView(emptyDiscovered);emptyDiscovered=null;discoveryTitle=null;discoverySubtitle=null;}
            for(Map.Entry<String,String> e:devices.entrySet()){
                String a=e.getKey();TextView nameLabel=discoveredNames.get(a);
                if(nameLabel!=null){setDeviceText(nameLabel,e.getValue());continue;}
                nameLabel=label(e.getValue(),15,INK,true);Button connect=btn("Connect",true,()->{if(!ready&&!busy)connect(a);});
                LinearLayout item=discoveryRow(nameLabel,label(a,13,SECOND,false),connect);deviceList.addView(item);anchor(item,"discovered:"+a);
                discoveredCards.put(a,item);discoveredNames.put(a,nameLabel);discoveredButtons.put(a,connect);
            }
        }
        updateDiscoveryStatus();if(pos!=null)restoreScroll(pos);
    }
    @Override public void trace(String line){if(traces.size()>=350)traces.removeFirst();traces.addLast(java.time.LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss.SSS"))+"  "+line);}
    String logText(){return "H613 Sync 0.1.7 • Android "+Build.VERSION.RELEASE+"\n"+String.join("\n",traces);}
    void copyLog(){android.content.ClipboardManager c=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);c.setPrimaryClip(ClipData.newPlainText("H613 Sync BLE",logText()));toast("Log copied");}
    void showLog(){ScrollView sc=new ScrollView(this);TextView t=label(logText(),12,INK,false);t.setTypeface(Typeface.MONOSPACE);t.setTextIsSelectable(true);pad(t,16);sc.addView(t);new AlertDialog.Builder(this).setTitle("Bluetooth log").setView(sc).setNegativeButton("Close",null).setPositiveButton("Copy",(d,w)->copyLog()).show();}
    boolean permission(){if(checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN)==PackageManager.PERMISSION_GRANTED&&checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)==PackageManager.PERMISSION_GRANTED)return true;requestPermissions(new String[]{Manifest.permission.BLUETOOTH_SCAN,Manifest.permission.BLUETOOTH_CONNECT},PERM);return false;}
    void scan(){if(!permission())return;devices.clear();drawDevices();ble.scan();}
    void connect(String address){if(!permission())return;manualDisconnected=false;activeAddress=address;ble.connect(address);}
    @Override public void onRequestPermissionsResult(int r,String[] p,int[] g){super.onRequestPermissionsResult(r,p,g);if(r==PERM){if(g.length==2&&g[0]==0&&g[1]==0)scan();else toast("Bluetooth requires Nearby devices permission.");}}
    @Override public void status(String s,boolean r,boolean b){status=s;ready=r;busy=b;if(r&&!activeAddress.isEmpty()&&!activeAddress.equals(prefs.getString("last_address","")))prefs.edit().putString("last_address",activeAddress).apply();if(!r){listKnown=false;remote.clear();fwInfo=null;fwOffer=null;if(!fwWorking&&fwSession!=null)fwStatus="Connect the strap to check for updates.";}if(s.startsWith("Reading workout list"))listKnown=false;if(statusView!=null)setDeviceText(statusView,s);updateBadge();if(page==1)updateDevice();else if(page==0)updateTraining();else updateFirmwareUI();if(!foreground&&r&&!b&&ble!=null)ble.disconnect();}
    @Override public void device(String n,String a){if(!Objects.equals(devices.put(a,n),n))drawDevices();}
    @Override public void files(List<String> list){
        if(!ready)return;remote.clear();remote.addAll(list);listKnown=true;if(page==0)refreshWorkouts();else if(page==1)updateDevice();
        if(autoDownload()&&foreground){ArrayList<String> pending=remaining();trace("Auto-sync: "+pending.size()+" new / "+list.size()+" on strap");if(!pending.isEmpty())ble.download(pending);}
    }
    @Override public void battery(int level){batteryLevel=level;if(page==1&&ready)updateDevice();}
    File rawDir(){File dir=new File(getFilesDir(),"originals");dir.mkdirs();return dir;}
    void loadLocal(){File[] files=rawDir().listFiles();if(files!=null)for(File f:files){try{if(Protocol.safeName(f.getName())){Fit.Workout w=Fit.parse(Files.readAllBytes(f.toPath()));local.put(f.getName(),w);fingerprints.putIfAbsent(SyncIndex.fingerprint(w),f.getName());}}catch(Exception ignored){}}}
    @Override public void file(String name,byte[] bytes){try{String key=storeRaw(name,bytes);if(!activeAddress.isEmpty())prefs.edit().putString(SyncIndex.association(activeAddress,name),key).apply();trace("Saved and verified: "+name+" → "+key);if(page==0)refreshWorkouts();}catch(Exception e){toast("Could not save: "+e.getMessage());ble.fail("Local storage error.");}}
    String storeRaw(String key,byte[] bytes)throws IOException{
        Fit.Workout w=Fit.parse(bytes);if(!Protocol.safeName(key))throw new IOException("Invalid filename.");
        String fp=SyncIndex.fingerprint(w);String existing=fingerprints.get(fp);if(existing!=null&&local.containsKey(existing)){trace("Duplicate skipped: "+key);return existing;}
        Set<String> occupied=new HashSet<>(local.keySet());String[] paths=rawDir().list();if(paths!=null)Collections.addAll(occupied,paths);key=SyncIndex.freeName(key,occupied);
        File out=new File(rawDir(),key),tmp=new File(rawDir(),key+".tmp");Files.write(tmp.toPath(),bytes);Files.move(tmp.toPath(),out.toPath(),StandardCopyOption.REPLACE_EXISTING);local.put(key,w);fingerprints.put(fp,key);return key;
    }
    void showChart(Fit.Workout w){
        LinearLayout content=vertical();pad(content,16);content.addView(label(timeFmt.format(w.instant())+"  •  "+duration(w.duration()),14,SECOND,false));
        content.addView(new HeartChart(w),new LinearLayout.LayoutParams(-1,dp(240)));
        LinearLayout metrics=horizontal();metric(metrics,"MIN",String.valueOf(w.min()),"bpm");metric(metrics,"AVG",String.valueOf(w.avg()),"bpm");metric(metrics,"MAX",String.valueOf(w.max()),"bpm");content.addView(metrics);
        new AlertDialog.Builder(this).setTitle("Workout heart rate").setView(content).setPositiveButton("Close",null).show();
    }
    class HeartChart extends View{
        final Fit.Workout w;final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        HeartChart(Fit.Workout w){super(MainActivity.this);this.w=w;setContentDescription("Workout heart rate chart");}
        @Override protected void onDraw(Canvas c){super.onDraw(c);float left=dp(38),right=getWidth()-dp(10),top=dp(16),bottom=getHeight()-dp(30);if(right<=left||bottom<=top)return;
            int lo=(w.min()/10)*10,hi=(int)Math.ceil(w.max()/10.0)*10;if(hi<=lo)hi=lo+10;
            p.setTypeface(Typeface.DEFAULT);p.setTextSize(dp(11));p.setStrokeWidth(dp(1));p.setStyle(Paint.Style.FILL);
            for(int i=0;i<=4;i++){float y=bottom-(bottom-top)*i/4f;p.setColor(OUTLINE);c.drawLine(left,y,right,y,p);p.setColor(SECOND);c.drawText(String.valueOf(Math.round(lo+(hi-lo)*i/4f)),dp(2),y+dp(4),p);}
            p.setColor(SECOND);c.drawText("0:00",left,bottom+dp(19),p);String dur=duration(w.duration());c.drawText(dur,right-p.measureText(dur),bottom+dp(19),p);
            Path line=new Path();boolean first=true;long previous=-1;for(Fit.Sample sample:w.samples){float x=left+(right-left)*(float)(sample.time-w.start)/Math.max(1,w.duration());float y=bottom-(bottom-top)*(sample.hr-lo)/(float)(hi-lo);if(first||sample.time-previous>30){line.moveTo(x,y);first=false;}else line.lineTo(x,y);previous=sample.time;}
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(dp(2));p.setStrokeJoin(Paint.Join.ROUND);p.setColor(TEAL);c.save();c.clipRect(left,top,right,bottom);c.drawPath(line,p);c.restore();
        }
    }
    Fit.Profile loadProfile(){Fit.Profile p=new Fit.Profile();try{p.birth=LocalDate.parse(prefs.getString("birth",""));}catch(Exception ignored){}p.weight=prefs.getFloat("weight",0);p.height=prefs.getFloat("height",0);p.vo2=prefs.getFloat("vo2",0);p.male=prefs.getBoolean("male",true);return p;}
    EditText field(LinearLayout c,String name,String value,boolean decimal){c.addView(label(name,14,SECOND,true));EditText e=new EditText(this);e.setSingleLine(true);e.setText(value);e.setTextSize(17);e.setInputType(InputType.TYPE_CLASS_NUMBER|(decimal?InputType.TYPE_NUMBER_FLAG_DECIMAL:0));e.setMinHeight(dp(52));gap(c,4);c.addView(e);gap(c,14);return e;}
    String val(double n){return n==0?"":(n==Math.floor(n)?String.valueOf((int)n):String.valueOf(n));}
    double num(EditText e){String s=e.getText().toString().trim().replace(',','.');return s.isEmpty()?0:Double.parseDouble(s);}
    void profilePage(){
        header("Export");LinearLayout sportCard=card(body);sportCard.addView(label("Default activity type",15,INK,true));
        Spinner defaultPick=new Spinner(this);defaultPick.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,SPORTS));defaultPick.setSelection(Math.max(0,Arrays.asList(SPORTS).indexOf(defaultSport())));gap(sportCard,8);defaultPick.setMinimumHeight(dp(48));sportCard.addView(defaultPick);defaultPick.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){public void onItemSelected(AdapterView<?> v,View view,int pos,long id){prefs.edit().putString("default_sport",SPORTS[pos]).apply();}public void onNothingSelected(AdapterView<?> v){}});
        header("Profile details");LinearLayout c=card(body);c.addView(label("Date of birth",14,SECOND,true));
        final LocalDate[] date={profile.birth};Button birthday=btn(date[0]==null?"Choose date":date[0].toString(),false,()->{});birthday.setOnClickListener(v->{LocalDate d=date[0]==null?LocalDate.now().minusYears(40):date[0];DatePickerDialog picker=new DatePickerDialog(this,(view,y,m,day)->{date[0]=LocalDate.of(y,m+1,day);birthday.setText(date[0].toString());},d.getYear(),d.getMonthValue()-1,d.getDayOfMonth());picker.getDatePicker().setMaxDate(System.currentTimeMillis());picker.show();});addAction(c,birthday);gap(c,16);
        c.addView(label("Sex (energy estimation)",14,SECOND,true));Spinner gender=new Spinner(this);gender.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{"Male","Female"}));gender.setSelection(profile.male?0:1);gap(c,6);gender.setMinimumHeight(dp(48));c.addView(gender);gap(c,12);
        EditText wt=field(c,"Weight (kg)",val(profile.weight),true),ht=field(c,"Height (cm)",val(profile.height),true),vo=field(c,"VO₂max (optional, ml/kg/min)",val(profile.vo2),true);
        addBtn(c,"Save profile",true,()->{try{
            Fit.Profile p=new Fit.Profile();p.birth=date[0];p.male=gender.getSelectedItemPosition()==0;p.weight=num(wt);p.height=num(ht);p.vo2=num(vo);
            if(!p.valid()||p.birth.isAfter(LocalDate.now().minusYears(18))||p.birth.isBefore(LocalDate.now().minusYears(100))||p.vo2<0||p.vo2>100)throw new IllegalArgumentException("Check your profile details (adults only).");
            prefs.edit().putString("birth",p.birth.toString()).putBoolean("male",p.male).putFloat("weight",(float)p.weight).putFloat("height",(float)p.height).remove("rest").remove("max").putFloat("vo2",(float)p.vo2).apply();profile=p;toast("Profile saved");
        }catch(Exception e){toast(e.getMessage()==null?"Invalid data":e.getMessage());}});
        gap(c,12);c.addView(label("Minimum, average and maximum heart rate are calculated from the downloaded workout. When the FIT file contains no calories, the app estimates them from your profile. Data stays on your phone.",12,SECOND,false));
    }
    void exportDialog(String key,Fit.Workout w){
        String[] sports=SPORTS;int[] ids=SPORT_IDS;
        int selected=Arrays.asList(sports).indexOf(englishSport(prefs.getString("sport_"+key,defaultSport())));final int[] choice={Math.max(0,selected)};
        new AlertDialog.Builder(this).setTitle("Activity type").setSingleChoiceItems(sports,choice[0],(d,i)->choice[0]=i)
            .setNegativeButton("Cancel",null).setPositiveButton("Save FIT",(d,v)->{
                try{String sport=sports[choice[0]];prefs.edit().putString("sport_"+key,sport).apply();Integer kcal=profile.calories(w);
                    byte[] b=Fit.export(w,ids[choice[0]],kcal);Fit.Workout check=Fit.parse(b);if(check.samples.size()!=w.samples.size())throw new IOException("Incomplete export.");
                    save(b,sport.replace(' ','_')+"_"+nameFmt.format(w.instant())+".fit",key);refreshWorkouts();
                }catch(Exception e){toast("Export error: "+e.getMessage());}
            }).show();
    }
    void save(byte[] b,String name){save(b,name,null);}
    void save(byte[] b,String name,String key){pendingExport=b;pendingName=name;pendingExportKey=key;openingDocument=true;Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/octet-stream").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,name);startActivityForResult(i,SAVE);}
    void openFit(){openingDocument=true;startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE),OPEN);}
    byte[] readUri(Uri uri)throws IOException{try(InputStream in=getContentResolver().openInputStream(uri)){if(in==null)throw new IOException("File unavailable");ByteArrayOutputStream o=new ByteArrayOutputStream();byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(o.size()+n>25_000_000)throw new IOException("File too large");o.write(b,0,n);}return o.toByteArray();}}
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);openingDocument=false;if(result!=RESULT_OK||data==null||data.getData()==null){if(request==SAVE){pendingExport=null;pendingExportKey=null;}return;}
        try{if(request==SAVE&&pendingExport!=null){try(OutputStream out=getContentResolver().openOutputStream(data.getData(),"w")){if(out==null)throw new IOException("Unable to save.");out.write(pendingExport);}pendingExport=null;if(pendingExportKey!=null){prefs.edit().putLong("exported_"+pendingExportKey,System.currentTimeMillis()).apply();pendingExportKey=null;if(page==0)refreshWorkouts();}toast("Saved "+pendingName);}else if(request==OPEN){byte[] b=readUri(data.getData());Fit.Workout w=Fit.parse(b);String key=Long.toHexString(w.start).toUpperCase(Locale.ROOT)+".fit";storeRaw(key,b);if(page==0)refreshWorkouts();else{page=0;render();}toast("FIT imported");}}catch(Exception e){toast("Error: "+e.getMessage());}}
    void toast(String msg){Toast.makeText(this,msg,Toast.LENGTH_LONG).show();}
    @Override protected void onDestroy(){fwDestroyed=true;fwSession=null;fwInfo=null;fwOffer=null;fwExecutor.shutdownNow();if(ble!=null)ble.disconnect();super.onDestroy();}
}
