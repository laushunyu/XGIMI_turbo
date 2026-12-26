package local.h6.tuner;

import android.app.*;
import android.content.*;
import android.os.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

public final class MainActivity extends Activity {
    static final String FW="MediaTek/m7642_db/m7642:9/PPR2.180905.006.A1/xgimi03201755:user/release-keys";
    static final String[] KEYS={"vendor.mstar.vdec.lowlatencymode","vendor.mstar.vdec.gamemode","vendor.mstar.vdec.disable.intertunnel","vendor.mstar.media.videotalk","vendor.mstar.vdec.disable_mfcodec","ms.vsync_bridge.swdetile","vendor.mstar.render.planar","vendor.mstar.media.usespecivdec","vendor.trapezoid.xgimi.aa"};
    static final String[] VALUES={"","0","1"};
    static final int BG=0xff09131f, PANEL=0xff102132, ROW=0xff182e41, WHITE=0xfff2f8ff,
        DIM=0xffabc2d3, GREEN=0xff63efd0, GOLD=0xffffc578;
    final Handler ui=new Handler(Looper.getMainLooper());
    final ExecutorService pool=Executors.newSingleThreadExecutor();
    final String[] current=new String[2];
    TextView status;
    LinearLayout menu;
    int page;
    volatile boolean active;
    volatile boolean matched;
    boolean busy,warningShown,experimental;
    static boolean accessAllowed(boolean verified,boolean accepted){return verified||accepted;}
    boolean canAdjust(){return accessAllowed(matched,experimental);}
    void offerCompatibility(){
        if(matched||warningShown||!active||isFinishing()||isDestroyed())return;
        warningShown=true;
        new Panel().setTitle("此机型或固件未经验证")
            .setMessage("可尝试游戏画质和解码设置。不同固件的设置含义可能不同，回读成功也不能保证生效。\n"+
                "!可能黑屏、卡顿或断流。部分设置会保留，重启不一定能恢复。请先记录原值。\n"+
                "联动后请用「关闭与恢复」，单项修改请在原入口恢复。HD0、DLP 直写、XPR 和输出时序切换不可用。")
            .setNegativeButton("仅查看",null)
            .setPositiveButton("了解风险，本次试用",(d,i)->{
                experimental=true;
                refresh("兼容试用中，请逐项核对效果。看视频前请关闭游戏模式。",true);
            }).show();
    }
    float scale;
    long sampledAt;
    int px(int n){return Math.round(n*scale);}
    GradientDrawable shape(int c,int radius){
        GradientDrawable d=new GradientDrawable();d.setCornerRadius(px(radius));d.setColor(c);return d;
    }
    LinearLayout layout(LinearLayout p,boolean horizontal,int w,int h){
        LinearLayout l=new LinearLayout(this);l.setOrientation(horizontal?0:1);
        if(p!=null)p.addView(l,px(w),px(h));return l;
    }
    TextView text(LinearLayout p,String s,int size,int color,int w,int h){
        TextView t=new TextView(this);t.setText(s);t.setTextColor(color);
        t.setTextSize(0,px(size));t.setIncludeFontPadding(false);t.setGravity(Gravity.CENTER_VERTICAL);
        p.addView(t,px(w),px(h));return t;
    }
    void gap(LinearLayout p,int n){p.addView(new View(this),px(n),px(n));}
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().getDecorView().setSystemUiVisibility(5894);
        getWindow().getDecorView().post(()->{
            View screen=getWindow().getDecorView();
            scale=Math.min(screen.getWidth()/960f,screen.getHeight()/540f);
            if(scale<=0)scale=getResources().getDisplayMetrics().widthPixels/960f;
            refresh();
        });
    }
    // Only actions participate in D-pad navigation. Readings and reference data are plain text.
    final Map<Integer,View> controls=new LinkedHashMap<>();
    int focusId=10,homeId=10;
    TextView hint;
    boolean loaded;
    String lastMessage="";
    boolean warning;

    void note(String msg,boolean error){
        lastMessage=msg;warning=error;
        if(status!=null){status.setTextColor(error?GOLD:DIM);status.setText(msg);}
    }
    void go(int target){
        if(page==0)homeId=focusId;
        page=target;focusId=target==0?homeId:100+tab;
        lastMessage="";warning=false;build();
    }
    void decorate(View v,boolean focused,boolean enabled){
        GradientDrawable bg=shape(!enabled?PANEL:focused?0xff154340:ROW,13);
        if(focused)bg.setStroke(px(3),GREEN);
        v.setBackground(bg);v.setAlpha(enabled?1f:.62f);
    }
    void bind(LinearLayout view,int id,String help,Runnable click){
        boolean enabled=click!=null;
        decorate(view,false,enabled);
        if(!enabled)return;
        controls.put(id,view);
        view.setFocusable(true);view.setFocusableInTouchMode(true);
        view.setOnClickListener(v->click.run());
        view.setOnFocusChangeListener((v,f)->{
            decorate(v,f,true);
            if(f){focusId=id;hint.setText((page==5&&id==100&&locked(live)||page==0&&id>=11&&id<=20?"":"确定键   ")+help);}
        });
    }
    static final String[] QUICK={"LowLatency","VDEC","DisableTunnel","DlpDelay","MemcLevel","3DNR","state","GameState","PQGame","AA"};
    static final String[] SHORT={"低延迟解码","MStar 游戏模式","内部通道","DLP 低延迟","运动补偿","3D 降噪","游戏模式","联动详情","PQ 游戏标志","梯形抗锯齿"};
    static final String[] GROUP={"解码","解码","送显","投影","画质","画质","画质","对照","显示","校正"};
    static final String[] WHY={
        "解好就交帧，减少排队等待","请求低延迟解码，尝试内部通道",
        "尝试直接送帧，实际通道未知","按确定查看硬件读数和输出配置",
        "插帧需等后续画面，高档可能明显延迟",
        "跨帧降噪可能拖影，延迟影响未测","选择原厂、助手或关闭","查看画质与解码的联动变化","独立调整显示驱动，可能影响插帧","平滑校正后的斜边，不改变四角位置"};
    static final String[] GUIDE={
        "MStar 低延迟解码   ·   进入游戏路径时自动请求。按确定查看独立设置。",
        "MStar 游戏模式   ·   进入游戏路径后请求尽早交帧，未禁止时尝试建立内部通道。",
        "MStar 内部通道   ·   允许后可尝试直接送帧。无法据此判断已绕过插帧或梯形校正。",
        "DLP 低延迟（实验）   ·   按确定切换，缩短投影处理时间。支持内置 4K60 和 1080p120。",
        "运动补偿   ·   高档让移动更顺滑，但操作可能明显滞后。游戏建议关，按确定看原理。",
        "3D 降噪   ·   高档可减轻噪点，也可能抹掉细节。按确定看开关差异。",
        "游戏模式   ·   选择极米 HDMI、助手游戏模式或关闭。MStar 解码独立保留。",
        "查看画质与解码设置的联动变化。",
        "PQ 游戏标志   ·   显示驱动的游戏状态。按确定单独调整，开启可能关闭插帧。",
        "梯形抗锯齿   ·   按确定调整。仅修改平滑斜边的设置，切换画质可能覆盖此值。"};
    final TextView[] reasons=new TextView[SHORT.length];
    static boolean tunnelBlocked(String v){return "1".equals(v)||"true".equalsIgnoreCase(v);}
    static String tunnelPlan(String v){
        return tunnelBlocked(v)?"已禁止":valid(v)?"尝试建立":"条件未知";
    }
    static String decoderPlan(Map<String,String> m){
        String v=raw(m,"DisableTunnel");
        return "游戏路径自动请求低延迟解码，"+(tunnelBlocked(v)?"内部通道已被禁止，游戏模式不会解除限制。":
            valid(v)?"并尝试内部通道。实际通道未知。":"通道限制未知，只有未禁止时才尝试建立。");
    }
    static final String[] GOAL={"1","1","0",null,"0","0"};
    final TextView[] quickValue=new TextView[SHORT.length];
    TextView masterValue,masterHint,masterCount,profile;
    View dlpToggle;
    View newDlpToggle(){
        return new View(this){
            final Paint brush=new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas c){
                boolean known=validDlp(dlpSample),on=known&&(dlpSample&1)==1;
                brush.setColor(on?GREEN:known?0xff516778:0xff354858);
                c.drawRoundRect(new RectF(px(6),px(3),px(50),px(25)),px(11),px(11),brush);
                brush.setColor(on?BG:known?WHITE:DIM);
                c.drawCircle(px(!known?28:on?39:17),px(14),px(8),brush);
                if(!known){brush.setColor(BG);c.drawRect(px(24),px(13),px(32),px(15),brush);}
            }
        };
    }
    // Never restore a verified device's hardware backup on an unverified firmware.
    static String settingsName(boolean verified,String fingerprint,String name){
        return verified?name:"trial."+Integer.toHexString(fingerprint.hashCode())+"."+name;
    }
    SharedPreferences settings(String name){
        return getSharedPreferences(settingsName(matched,Build.FINGERPRINT,name),MODE_PRIVATE);
    }
    SharedPreferences session(){return settings("gameSession");}
    String quickLabel(int i,String v){
        if(i==3)return dlpLabel(dlpSample);
        if(v==null)return "不可读";
        if(i==2)return "1".equals(v)||"true".equalsIgnoreCase(v)?"禁止":"0".equals(v)?"允许尝试":v.isEmpty()?"未禁止":"未知";
        if(i<2)return "1".equals(v)?"开":"0".equals(v)?"关":"系统决定";
        return display(QUICK[i],v).split(" ")[0];
    }
    void dashboard(){
        LinearLayout main=layout(menu,true,871,284);
        LinearLayout hero=layout(main,false,253,284);
        hero.setGravity(Gravity.CENTER_HORIZONTAL);
        gap(hero,19);
        text(hero,"H6  /  串流配置",15,DIM,240,26).setGravity(Gravity.CENTER);
        hero.addView(new View(this){
            protected void onDraw(Canvas c){
                Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
                p.setColor(GREEN);p.setStrokeWidth(px(5));p.setStrokeCap(Paint.Cap.ROUND);p.setStyle(Paint.Style.STROKE);
                c.drawArc(new RectF(px(16),px(19),px(72),px(75)),-54,288,false,p);
                c.drawLine(px(44),px(11),px(44),px(43),p);
            }
        },px(88),px(87));
        TextView name=text(hero,"串流游戏模式",25,WHITE,240,39);
        name.setGravity(Gravity.CENTER);name.setTypeface(Typeface.DEFAULT_BOLD);
        masterValue=text(hero,"",18,GREEN,242,33);masterValue.setGravity(Gravity.CENTER);
        masterCount=text(hero,"",14,DIM,242,27);masterCount.setGravity(Gravity.CENTER);
        masterHint=text(hero,"",15,WHITE,214,36);masterHint.setGravity(Gravity.CENTER);
        masterHint.setBackground(shape(0x3300d7b2,10));
        bind(hero,10,matched?"串流联动画质、MStar 和 DLP 低延迟（实验）。关闭时恢复 DLP 原值，不调整梯形。":
            experimental?"尝试联动原厂游戏画质和 MStar 解码，跳过 DLP。":"仅查看，重新打开助手可选择兼容试用。",this::gamePreview);
        gap(main,12);
        LinearLayout group=layout(main,false,606,284);
        int[] tiles={6,1,4,0,5,2,8,9,3,7};
        for(int r=0;r<tiles.length/2;r++){
            if(r>0)gap(group,6);
            LinearLayout line=layout(group,true,606,52);
            for(int c=0;c<2;c++){
                if(c>0)gap(line,10);
                final int i=tiles[r*2+c];
                boolean child=r==1||r==2;
                if(child){
                    LinearLayout stem=layout(line,false,14,52);
                    stem.setGravity(Gravity.CENTER);
                    View bar=new View(this);bar.setBackgroundColor(c==0?0xff558cae:0xff398c83);
                    stem.addView(bar,px(3),px(44));
                }
                int width=child?284:298;
                LinearLayout tile=layout(line,false,width,52);
                tile.setPadding(px(12),px(1),0,0);
                LinearLayout top=layout(tile,true,width-24,28);
                int prefix=child?0:39, title=i==3?98:child?124:i==6?90:i>=8?120:145;
                if(!child)text(top,GROUP[i],14,r==0?GREEN:DIM,prefix,28);
                text(top,SHORT[i],17,WHITE,title,28).setTypeface(Typeface.DEFAULT_BOLD);
                if(i==3){
                    top.setGravity(Gravity.CENTER_VERTICAL);
                    TextView badge=text(top,"实验",12,GOLD,36,20);
                    badge.setGravity(Gravity.CENTER);badge.setBackground(shape(0x36f2ad45,6));
                }
                quickValue[i]=text(top,"",15,GREEN,width-24-prefix-title-(i==3?92:0),28);
                quickValue[i].setGravity(Gravity.CENTER_VERTICAL|Gravity.END);
                if(i==3){dlpToggle=newDlpToggle();top.addView(dlpToggle,px(56),px(28));}
                reasons[i]=text(tile,WHY[i],13,DIM,width-18,20);
                bind(tile,11+i,GUIDE[i],()->quick(i));
            }
        }
        gap(menu,12);
        LinearLayout footer=layout(menu,true,871,52);
        String[] items={"切换画质模式","全部设置","技术详情","启动 Moonlight","冷重启"};
        Runnable[] actions={this::profileMenu,()->{tab=0;go(5);},()->{tab=1;go(5);},this::launch,this::coldRestart};
        for(int i=0;i<items.length;i++){
            if(i>0)gap(footer,9);
            int width=i==0?211:i==3?180:148;
            LinearLayout b=layout(footer,true,width,51);
            TextView label=text(b,items[i],16,WHITE,width,51);
            label.setGravity(Gravity.CENTER);
            if(i==0)profile=label;
            bind(b,21+i,i==4?"打开极米电源菜单，选择「重启」完整重启系统。串流将断开，返回键取消。":items[i],actions[i]);
        }
        paintReadings();
    }
    void paintReadings(){
        paintHd0();
        if(page!=0||masterValue==null)return;
        profile.setText("画质模式   ·   "+profileName(live)+"   ›");
        boolean factoryOn=nativeOn(live),decoderOn="1".equals(raw(live,"VDEC"));
        boolean manual=customOn(live);
        quickValue[6].setText(manual?"助手  ›":customSaved()?"待恢复  ›":factoryOn?"极米 HDMI  ›":preferNative(live)?"关闭  ›":"不可调");
        quickValue[6].setTextColor(manual||factoryOn?GREEN:customSaved()?GOLD:WHITE);
        reasons[6].setText(manual?"助手游戏模式，可调整插帧和降噪":customSaved()?"选择关闭以恢复自定义画质":factoryOn?"原厂锁定插帧和降噪，选助手可调整":"选择极米 HDMI、助手或关闭");
        quickValue[7].setText("查看 ›");
        String flag=raw(live,"Param9"),aa=raw(live,"AA");
        boolean pqOn="开 · 1".equals(flag),pqOff="关 · 0".equals(flag);
        quickValue[8].setText((pqOn?"开":pqOff?"关":"未知")+(matched&&hdSnapshot(live)!=0?"  ›":" · 只读"));
        reasons[8].setText(!matched?"当前设备未验证，跳过驱动读写":restoreLevel(live)>0?"插帧与菜单不一致，按确定可恢复":WHY[8]);
        reasons[8].setTextColor(restoreLevel(live)>0?GOLD:DIM);
        quickValue[8].setTextColor(pqOn?GREEN:pqOff?WHITE:DIM);
        boolean aaReady=editable(live,"AA");
        quickValue[9].setText(("1".equals(aa)?"开":"0".equals(aa)?"关":"未知")+(aaReady?"  ›":" · 只读"));
        quickValue[9].setTextColor(!aaReady?DIM:"1".equals(aa)?GREEN:WHITE);
        SharedPreferences prefs=session();
        boolean running=prefs.getBoolean("active",false),diff=false;
        for(int i=0;i<6;i++){
            String k=QUICK[i],v=raw(live,k);
            boolean available=GOAL[i]!=null&&editable(live,k);
            boolean met=available&&meets(i,v);

            boolean changed=prefs.contains(k)&&(!prefs.getString(k+".scope","").equals(scope(live,k))||!met);
            diff|=changed;
            quickValue[i].setText(i>=4&&locked(live)?quickLabel(i,v)+" · 只读":quickLabel(i,v));
            quickValue[i].setTextColor(changed?GOLD:!available?DIM:met?GREEN:WHITE);
            if(i==3){
                quickValue[i].setText(validDlp(dlpSample)?dlpLabel(dlpSample):"—");
                dlpToggle.invalidate();
                dlpToggle.setContentDescription("DLP 低延迟，实验，"+dlpLabel(dlpSample));
                quickValue[i].setTextColor(dlpSample==DLP_NONE?DIM:(dlpSample>>>56)!=0?GOLD:(dlpSample&255)==1?GREEN:WHITE);
                int hz=num(raw(live,"verticalFreq")),height=num(raw(live,"currentVerticalRes"));
                String out=hz>0&&height>0?(height==2160?"4K":height+"p")+" "+hz+"Hz":"输出未知";
                String x=raw(live,"DlpXPRMode");
                reasons[i].setText(out+" · XPR "+("true".equals(x)?"开":"false".equals(x)?"关":"—")+" · "+(validDlp(dlpSample)?dlpTime:dlpLabel(dlpSample)));
            }
            if(i>=4){
                boolean high="3".equals(v);
                reasons[i].setTextColor(high?GOLD:DIM);
                quickValue[i].setTextColor(high?GOLD:"0".equals(v)?GREEN:WHITE);
                reasons[i].setText(i==4?(high?"高档插帧更顺滑，可能明显增加延迟":"插帧要等后续画面，游戏建议关"):(high?"强降噪可能拖影，延迟影响未测":"跨帧减噪可能拖影，游戏建议关"));
            }
            if(i==0){
                quickValue[i].setText(decoderOn?"随游戏请求":"独立 · "+quickLabel(0,v));
                quickValue[i].setTextColor(decoderOn||"1".equals(v)?GREEN:DIM);
                reasons[i].setText("尽早交帧，减少排队   ·   独立设置 "+quickLabel(0,v));
            }
            if(i==2){
                quickValue[i].setText(decoderOn?tunnelPlan(v):quickLabel(2,v));
                quickValue[i].setTextColor(tunnelBlocked(v)?GOLD:decoderOn?GREEN:DIM);
                reasons[i].setText(tunnelBlocked(v)?"已阻止游戏模式建立直接送帧通道":"解码器尝试直接送帧，实际路径未知");
                reasons[1].setText(tunnelBlocked(v)?"请求低延迟解码，内部通道已禁止":WHY[1]);
                reasons[1].setTextColor(tunnelBlocked(v)?GOLD:DIM);
            }
        }
        boolean both=(factoryOn||manual)&&decoderOn;
        boolean linked=prefs.contains(DLP_BACKUP),known=validDlp(dlpSample),dlpOn=known&&(dlpSample&1)==1;
        diff=running&&(!both||diff||(linked&&known&&!dlpOn));
        masterValue.setText(!running?"未开启":diff?"已部分变更":!linked?"已开启 · 未联动 DLP":!known?"DLP 待核对":"已开启");
        masterValue.setTextColor(!running?WHITE:diff||!linked||!known?GOLD:GREEN);
        masterCount.setText((manual?"助手":factoryOn?"极米":"画质关")+" · MStar "+quickLabel(1,raw(live,"VDEC"))+" · DLP "+(known?dlpLabel(dlpSample):"—"));
        masterHint.setText(running?"关闭与恢复   ›":"预览并开启   ›");
    }
    static String profileName(Map<String,String> m){
        String mode=raw(m,"PictureMode");
        if(mode==null)return "未知";
        if("0".equals(raw(m,"CurrentInputSource"))){
            if("10".equals(mode))return "AI 画质";
            if("1".equals(mode))return "电影";
            if("3".equals(mode))return "自定义";
            if("4".equals(mode))return "隐藏游戏";
        }
        return "模式 "+mode;
    }
    void profileMenu(){
        if(!ready())return;
        if(customSaved()){note("请先在游戏模式中选关闭，再切换图像模式",true);return;}
        if(nativeOn(live)){note("请先退出极米 HDMI 游戏模式，再切换画质",true);return;}
        Map<String,String> before=live;
        if(before==null||!"0".equals(before.get("CurrentInputSource"))||num(before.get("PictureMode"))<0){factory();return;}
        ArrayList<String> items=new ArrayList<>();
        ArrayList<Integer> modes=new ArrayList<>();
        for(int mode:new int[]{10,1,3,4}){
            if(num(before.get("PictureMode"))==mode)continue;
            modes.add(mode);
            items.add(mode==10?"AI 画质   ·   画质微调只读":mode==1?"电影   ·   可调整插帧和降噪":mode==3?"自定义   ·   保留独立画质设置":"隐藏游戏   ·   本机实测拒绝");
        }
        items.add("其他模式   ·   打开极米设置");
        new Panel().setTitle("画质模式   /   "+profileName(before))
            .setItems(items.toArray(new String[0]),(d,n)->{
                if(n==modes.size()){factory();return;}
                int mode=modes.get(n);
                if(mode==4){infoDialog("隐藏游戏模式 4","本机已将游戏模式独立，普通画质接口会拒绝模式 4。请使用首页的极米 HDMI 游戏模式。",false);return;}
                Panel confirm=new Panel().setTitle("切换到"+items.get(n).split(" ")[0]+"？")
                    .setMessage(("加载原厂画质时可能重新开启插帧，增加操作延迟。")+
                        "\n\n切换后请核对运动补偿及降噪档位。")
                    .setNegativeButton("取消",null).setPositiveButton("切换",(x,y)->changeProfile(before,mode)).show();
                confirm.getButton(-2).requestFocus();
            }).setNegativeButton("取消",null).show();
    }
    void changeProfile(Map<String,String> before,int mode){
        if(!ready())return;
        beginChange("切换图像模式","检查输入源和当前画质");
        pool.execute(()->{
            boolean fail=true;String message;
            try{
                Object tv=manager("GmTvManager");
                Map<String,String> now=new HashMap<>();
                readValue(now,tv,"CurrentInputSource",null);
                readValue(now,tv,"PictureMode",0);
                if(!"0".equals(now.get("CurrentInputSource"))||!before.get("PictureMode").equals(now.get("PictureMode")))
                    throw new IOException("输入或图像模式已变化，请重新确认");
                step("切换到"+profileLabel(""+mode),"等待极米加载新的画质参数");
                if(!Boolean.TRUE.equals(tv.getClass().getMethod("setPictureMode",int.class,int.class).invoke(tv,0,mode)))
                    throw new IOException("原厂接口未确认，请核对当前模式");
                SystemClock.sleep(800);
                step("核对图像模式","重新读取输入源和"+profileLabel(""+mode)+"设置");
                Map<String,String> after=sampleDisplay(readProps());
                if(!"0".equals(after.get("CurrentInputSource"))||num(after.get("PictureMode"))!=mode)
                    throw new IOException("画质回读与目标不同，请打开原厂菜单核对");
                message="已切换到"+profileName(after)+"。切换画质不会自动启动串流游戏模式";fail=false;
            }catch(IOException e){message=e.getMessage();}
            catch(Exception|LinkageError e){message="切换未确认，请到极米原厂设置查看";}
            String result=message;boolean warn=fail;
            ui.post(()->{busy=false;if(!isDestroyed())refresh(result,warn);});
        });
    }
    String impact(String k,String to,Map<String,String> m){
        boolean on="1".equals(raw(m,"VDEC"));
        switch(k){
            case "MemcLevel":
                return "#运动补偿如何影响操作\n投影仪要等到后一帧，才能估算物体的移动并补出中间画面。这个等待可能让操作反馈变慢。\n"+
                    "|关  ·  游戏建议|无需等插帧，低帧率时可能卡顿\n|低 / 中|平滑运动，仍可能增加等待\n"+
                    "|高|更顺滑，可能明显增加延迟\n"+
                    ("4".equals(to)?"!旁路是独立档位，不能确认硬件跳过了哪些处理。":"H6 各档延迟未实测，强度加倍不代表延迟加倍。");
            case "3DNR":
                return "#为什么降噪会影响运动画面\n对比连续画面能减少噪点，也可能留下上一帧的轮廓。\n"+
                    "|关  ·  游戏建议|保留细节，噪点也更明显\n|低 / 中|减少噪点，细节可能变软\n|高|降噪更强，可能拖影\n"+
                    "拖影和操作延迟是两回事。额外处理可能增加等待，H6 未实测。";
            case "VDEC":
                return "1".equals(to)?"#MStar 会联动两项\n"+decoderPlan(m)+"\n两项独立设置保持原值。":
                    "取消这项游戏请求后，解码可能等待更久。低延迟仍可由播放器或独立设置请求。";
            case "LowLatency":
                return "#MStar 低延迟解码\n尽早交出已解好的画面，减少排队。关闭独立请求可能增加等待。\n"+
                    (on?"当前游戏模式已开。即使独立设置关闭，进入游戏路径时仍会请求低延迟。":"播放器也可能自行请求低延迟。");
            case "DisableTunnel":
                return "#MStar 内部通道\n"+("1".equals(to)?"!禁止后，游戏路径也会跳过这次通道初始化。其他送显路径可能增加排队。":
                    "允许解码器尝试直接送帧，减少中间交接。能否建立取决于播放器和固件。")+"\n无法据此确认已绕过插帧或梯形校正。";
            case "AA":return "#梯形抗锯齿\n开启时平滑梯形变换产生的锯齿。关闭后斜边可能更明显，对延迟的影响未测。\n只修改全局属性，不写校正坐标。属性值不代表硬件已生效。";
            case "Sharpness":return "锐度增强物体边缘。过高可能产生白边，额外处理对 H6 延迟的影响未测。";
            case "UcdLevel":return "这项处理的具体作用及延迟影响尚未确认。";
            case "Brightness":case "Contrast":case "Saturation":case "ColorTemperature":case "TvGammaLevel":
                return "主要改变亮度或色彩，通常无需等待后续画面。本机各档延迟差异未实测。";
            default:return "该项对本机串流延迟的影响尚未确认。";
        }
    }
    String optionText(String k,String v){
        if(k.equals("AA"))return "1".equals(v)?"开启   ·   平滑斜边":"关闭   ·   与原厂游戏预设一致";
        if(k.equals("DisableTunnel"))return "1".equals(v)?"禁止通道   ·   游戏模式也跳过":"0".equals(v)?"允许尝试   ·   不保证建立":"跟随系统   ·   清除禁用设置";
        if(k.equals("LowLatency"))return "1".equals(v)?"独立请求低延迟":"0".equals(v)?"关闭独立请求   ·   游戏仍可请求":"跟随系统   ·   清除独立设置";
        if(k.equals("VDEC"))return "1".equals(v)?"开启   ·   请求低延迟，按条件尝试内部通道":"0".equals(v)?"关闭   ·   保留独立设置":"跟随系统   ·   清除游戏属性";
        String label=display(k,v);
        if(k.equals("MemcLevel"))return label+("0".equals(v)?"    游戏建议，减少插帧等待":"3".equals(v)?"    更顺滑，延迟风险高":"4".equals(v)?"    效果未核实":"    运动更平滑，可能增加等待");
        if(k.equals("3DNR"))return label+("0".equals(v)?"    游戏建议，噪点可能更明显":"3".equals(v)?"    可能拖影或损失细节":"    减少噪点，延迟影响未测");
        return v.isEmpty()?"跟随系统   ·   清除手动设置":label;
    }
    void quick(int i){
        if(i==6){modePicker();return;}
        if(i==7){linkage();return;}
        if(i==8){displayFlags();return;}
        if(i==9){edit(4,Arrays.asList(FIELDS[4]).indexOf("AA"));return;}
        if(i==3){
            if(dlpEligible(live,dlpSample))confirmDlpWrite();
            else if(dlpSupported(live))sampleDlpOnce();
            else dlpInfo();
            return;
        }
        if(i==4||i==5){
            String key=QUICK[i];boolean can=editable(live,key);
            String body=impact(key,raw(live,key),live);
            if(!can)body+=nativeOn(live)?"\n!原厂已锁定。在「游戏模式」中选助手即可调整。":"\n!当前只读，请检查输入源及 AI 画质。";
            Panel panel=new Panel().setTitle(SHORT[i]+"   /   当前 "+quickLabel(i,raw(live,key))).setMessage(body);
            if(can)panel.setNegativeButton("返回",null).setPositiveButton("选择档位",(a,b)->{tab=0;edit(Arrays.asList(FIELDS[0]).indexOf(key));});
            else panel.setPositiveButton("知道了",null);
            panel.show();return;
        }
        tab=2;
        edit(Arrays.asList(FIELDS[tab]).indexOf(QUICK[i]));
    }
    void factory(){
        try{
            Intent intent=new Intent("com.xgimi.settings.SETTINGS");
            intent.setClassName("com.android.newsettings","com.xgimi.newsettings.SettingService");
            if(startService(intent)==null)throw new IllegalStateException();
            note("在亮度与显示中查看图像模式和游戏模式",false);
        }catch(RuntimeException e){note("请用遥控器进入极米设置 → 亮度与显示",true);}
    }
    // Created only for confirmed changes. Background polling never opens a window.
    final class ChangeProgress {
        final Dialog window=new Dialog(MainActivity.this,android.R.style.Theme_Material_NoActionBar);
        final long started=SystemClock.elapsedRealtime();
        final TextView elapsed,phase,detail,footer;
        final FrameLayout history;
        final LinearLayout stage;
        final View icon;
        final Runnable clock=new Runnable(){
            public void run(){
                if(!window.isShowing()||done)return;
                elapsed.setText("已用 "+((SystemClock.elapsedRealtime()-started)/1000)+" 秒");
                ui.postDelayed(this,1000);
            }
        };
        boolean done;
        String last="";
        ChangeProgress(String title){
            Window w=window.getWindow();
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            w.getDecorView().setSystemUiVisibility(5894);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);w.setDimAmount(.69f);
            window.setCancelable(false);
            LinearLayout card=layout(null,false,0,0);
            card.setPadding(px(26),px(18),px(26),px(17));
            GradientDrawable bg=shape(PANEL,18);bg.setStroke(px(1),0xff305064);card.setBackground(bg);
            LinearLayout header=layout(card,true,538,38);
            text(header,title,21,WHITE,407,38).setTypeface(Typeface.DEFAULT_BOLD);
            elapsed=text(header,"",14,DIM,131,38);elapsed.setGravity(Gravity.CENTER_VERTICAL|Gravity.END);
            gap(card,12);
            history=new FrameLayout(MainActivity.this);
            card.addView(history,px(538),0);
            stage=layout(card,true,538,102);
            stage.setBackground(shape(ROW,12));stage.setGravity(Gravity.CENTER_VERTICAL);
            gap(stage,18);
            icon=new View(MainActivity.this){
                final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
                final RectF ring=new RectF(px(4),px(4),px(44),px(44));
                protected void onDraw(Canvas c){
                    p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(px(4));p.setStrokeCap(Paint.Cap.ROUND);
                    p.setColor(0xff305064);c.drawOval(ring,p);
                    p.setColor(GREEN);
                    if(done){
                        c.drawOval(ring,p);
                        c.drawLine(px(15),px(24),px(22),px(31),p);
                        c.drawLine(px(22),px(31),px(34),px(17),p);
                    }else{
                        float angle=(SystemClock.elapsedRealtime()-started)%1200*0.3f;
                        c.drawArc(ring,angle,102,false,p);postInvalidateOnAnimation();
                    }
                }
            };
            stage.addView(icon,px(48),px(48));gap(stage,18);
            LinearLayout lines=layout(stage,false,438,84);
            phase=text(lines,"",23,GREEN,438,39);phase.setTypeface(Typeface.DEFAULT_BOLD);
            detail=text(lines,"",15,WHITE,438,45);
            gap(card,10);
            footer=text(card,"完成前请勿切换输入源或关闭投影仪",14,DIM,538,28);
            window.setOnDismissListener(d->{ui.removeCallbacks(clock);if(progress==this)progress=null;});
            window.setContentView(card);
            window.show();w.setLayout(px(592),-2);
            card.setAlpha(.5f);card.setTranslationY(px(8));
            card.animate().alpha(1f).translationY(0).setDuration(160).start();
            clock.run();
        }
        void advance(String name,String info,boolean completed){
            if(completed&&!last.isEmpty()){
                if(history.getChildCount()==4)history.removeViewAt(0);
                LinearLayout row=layout(null,true,0,0);
                gap(row,18);
                View tick=new View(MainActivity.this){
                    final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
                    protected void onDraw(Canvas c){
                        pen.setColor(GREEN);pen.setStrokeWidth(px(2));pen.setStrokeCap(Paint.Cap.ROUND);
                        c.drawLine(px(3),px(16),px(9),px(22),pen);
                        c.drawLine(px(9),px(22),px(21),px(9),pen);
                    }
                };
                row.addView(tick,px(26),px(32));gap(row,14);
                String label=last;
                if(last.contains(" / "))label+="    "+detail.getText();
                TextView line=text(row,label,16,DIM,470,32);
                line.setSingleLine();line.setEllipsize(android.text.TextUtils.TruncateAt.END);
                history.addView(row,px(538),px(32));
                int count=history.getChildCount(),visible=Math.min(3,count);
                history.getLayoutParams().height=px(visible*32+6);
                history.requestLayout();
                row.setTranslationY(px(visible*32));row.setAlpha(0f);
                for(int i=0;i<count;i++){
                    View item=history.getChildAt(i);
                    int pos=i+visible-count;
                    item.animate().cancel();
                    item.animate().translationY(px(32)*pos).alpha(pos<0?0f:pos==0&&visible==3?.68f:1f)
                        .setDuration(230).start();
                }
            }
            last=name;phase.setText(name);detail.setText(info);
            stage.animate().cancel();stage.setTranslationY(px(18));stage.setAlpha(.42f);
            stage.animate().translationY(0).alpha(1f).setDuration(230).start();
        }
        void step(String name,String info){
            if(done||!window.isShowing())return;
            if(name.equals(last)){detail.setText(info);return;}
            advance(name,info,!name.contains("未确认")&&!name.contains("未完成"));
        }
        void finish(String message,boolean error){
            if(done||!window.isShowing())return;
            done=true;ui.removeCallbacks(clock);
            if(error){
                close();
                if(!isFinishing()&&!isDestroyed())infoDialog("操作未完全确认","!"+message+"\n请检查当前读数后再继续。",false);
                return;
            }
            icon.invalidate();advance("操作完成",message,true);
            footer.setText("即将自动关闭");
            window.setCancelable(true);
            window.setOnKeyListener((d,k,e)->{
                if(k!=23&&k!=66)return false;
                if(e.getAction()==KeyEvent.ACTION_UP)close();
                return true;
            });
            ui.postDelayed(()->{if(window.isShowing())close();},1600);
        }
        void close(){ui.removeCallbacks(clock);window.dismiss();if(progress==this)progress=null;}
    }
    ChangeProgress progress;
    void beginChange(String title,String check){
        busy=true;note(check,false);
        if(progress!=null)progress.close();
        progress=new ChangeProgress(title);
        progress.step("核对当前设置",check);
    }
    void step(String phase,String detail){
        ui.post(()->{if(progress!=null&&!isDestroyed())progress.step(phase,detail);});
    }
    String profileLabel(String v){
        return "10".equals(v)?"AI 画质":"1".equals(v)?"电影":"3".equals(v)?"自定义":"图像模式 "+v;
    }
    String settingLabel(String k){
        if("AA".equals(k))return "梯形抗锯齿";
        int n=Arrays.asList(PQ).indexOf(k);
        if(n>=0)return PQ_NAMES[n];
        int i=index(k);
        if(i>=0&&i<3)return i==2?"内部通道限制":SHORT[i];
        return k;
    }
    final class Panel {
        String title="",body="";
        String[] items;
        int initial;
        Panel selected(int n){initial=n;return this;}
        DialogInterface.OnClickListener choose;
        final String[] labels=new String[6];
        final DialogInterface.OnClickListener[] actions=new DialogInterface.OnClickListener[6];
        final Button[] buttons=new Button[6];
        final Dialog dialog=new Dialog(MainActivity.this,android.R.style.Theme_Material_NoActionBar);
        Panel setTitle(String t){title=t;return this;}
        Panel setMessage(CharSequence t){body=t.toString();return this;}
        Panel setItems(String[] t,DialogInterface.OnClickListener a){items=t;choose=a;return this;}
        Panel action(int i,String s,DialogInterface.OnClickListener a){labels[i]=s;actions[i]=a;return this;}
        Panel setPositiveButton(String s,DialogInterface.OnClickListener a){return action(1,s,a);}
        Panel setNegativeButton(String s,DialogInterface.OnClickListener a){return action(2,s,a);}
        Panel setNeutralButton(String s,DialogInterface.OnClickListener a){return action(3,s,a);}
        Button getButton(int id){return buttons[-id];}
        Button choice(LinearLayout parent,String label,int w,int id,DialogInterface.OnClickListener act){
            Button b=new Button(MainActivity.this);
            b.setAllCaps(false);b.setText(label);b.setTextSize(0,px(16));b.setIncludeFontPadding(false);
            b.setFocusableInTouchMode(true);b.setFocusable(true);
            b.setGravity(id>=0?Gravity.CENTER_VERTICAL:Gravity.CENTER);
            b.setPadding(px(14),0,px(14),0);
            b.setStateListAnimator(null);
            View.OnFocusChangeListener style=(v,f)->{
                b.setTextColor(f?BG:WHITE);b.setBackground(shape(f?GREEN:ROW,9));
            };
            style.onFocusChange(b,false);b.setOnFocusChangeListener(style);
            b.setOnClickListener(v->{dialog.dismiss();if(act!=null)act.onClick(dialog,id);});
            parent.addView(b,px(w),px(42));return b;
        }
        void paragraph(LinearLayout p,String line){
            if(line.isEmpty())return;
            if(line.startsWith("|")){
                String[] cells=line.substring(1).split("\\|",-1);
                LinearLayout row=layout(p,true,564,31);row.setBackground(shape(ROW,7));
                gap(row,14);
                for(int i=0;i<cells.length;i++){
                    TextView cell=text(row,cells[i],15,i==0?DIM:i==cells.length-1?GREEN:WHITE,536/cells.length,31);
                    if("高".equals(cells[0]))cell.setTextColor(GOLD);
                    if(i>0)cell.setGravity(Gravity.CENTER_VERTICAL|Gravity.END);
                }
            }else{
                boolean warn=line.startsWith("!")||line.contains("断流")||line.contains("黑屏");
                boolean sub=line.startsWith("#");
                TextView t=text(p,line.replaceFirst("^[!#]",""),sub?14:16,warn?GOLD:sub?GREEN:WHITE,564,24);
                t.getLayoutParams().height=-2;t.setLineSpacing(px(3),1f);
                t.setMinHeight(px(23));
            }
            gap(p,5);
        }
        Panel show(){
            Window win=dialog.getWindow();
            win.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            win.getDecorView().setSystemUiVisibility(5894);
            win.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);win.setDimAmount(.69f);
            LinearLayout card=layout(null,false,0,0);
            card.setPadding(px(28),px(19),px(28),px(22));
            GradientDrawable bg=shape(PANEL,18);bg.setStroke(px(1),0xff305064);card.setBackground(bg);
            String[] parts=title.split(" +/ +",2);
            LinearLayout header=layout(card,true,564,38);
            text(header,parts[0],23,WHITE,parts.length>1?260:564,38).setTypeface(Typeface.DEFAULT_BOLD);
            if(parts.length>1){
                TextView meta=text(header,parts[1],14,GREEN,304,38);
                meta.setGravity(Gravity.CENTER_VERTICAL|Gravity.END);
            }
            gap(card,12);
            ScrollView scroll=new ScrollView(MainActivity.this);
            LinearLayout content=layout(null,false,0,0);
            scroll.addView(content,px(564),-2);
            Button first=null;
            if(items!=null&&!body.isEmpty())paragraph(content,body);
            if(items!=null)for(int i=0;i<items.length;i++){
                if(i>0)gap(content,5);
                Button b=choice(content,items[i],564,i,choose);
                if(i==initial)first=b;
            }else for(String line:body.split("\n"))paragraph(content,line.trim());
            content.measure(View.MeasureSpec.makeMeasureSpec(px(564),View.MeasureSpec.EXACTLY),0);
            card.addView(scroll,px(564),Math.min(px(344),content.getMeasuredHeight()));
            gap(card,13);
            LinearLayout bar=layout(card,true,564,42);bar.setGravity(Gravity.END);
            for(int i=5;i>0;i--)if(labels[i]!=null){
                if(bar.getChildCount()>0)gap(bar,10);
                buttons[i]=choice(bar,labels[i],labels[5]!=null?104:labels[4]!=null?126:labels[i].length()>5?168:138,-i,actions[i]);
            }
            if(items==null){
                scroll.setFocusable(false);
                dialog.setOnKeyListener((d,k,e)->{
                    if(k!=19&&k!=20)return false;
                    if(e.getAction()==0)scroll.smoothScrollBy(0,px(k==19?-100:100));
                    return true;
                });
            }
            dialog.setContentView(card);
            dialog.show();win.setLayout(px(622),-2);
            (first!=null?first:buttons[2]!=null?buttons[2]:buttons[1]).requestFocus();
            return this;
        }
    }
    void infoDialog(String title,String body,boolean link){
        Panel b=new Panel().setTitle(title).setMessage(body).setPositiveButton("知道了",null);
        if(link)b.setNeutralButton("打开极米设置",(d,j)->factory());
        Panel dialog=b.show();
        Button ok=dialog.getButton(-1);
        ok.setFocusableInTouchMode(true);ok.requestFocus();
    }
    static boolean internalBasic(Map<String,String> m){
        return "0".equals(raw(m,"CurrentInputSource"))&&"1".equals(raw(m,"GameModeOption"))&&"0".equals(raw(m,"type"));
    }
    boolean setInternalState(int value)throws Exception{
        step((value==0?"开启":"关闭")+"极米 HDMI 游戏模式",value==0?"请求原厂普通档，等待画质生效":"退出原厂普通档，等待原画质恢复");
        Object tv=manager("GmTvManager"),d=manager("DisplayManager");
        if(!Integer.valueOf(0).equals(tv.getClass().getMethod("getCurrentInputSource").invoke(tv))||
           !Integer.valueOf(1).equals(d.getClass().getMethod("getGameModeOption").invoke(d)))
            throw new IOException("输入源或游戏选项变化");
        return Boolean.TRUE.equals(d.getClass().getMethod("setGameModeState",int.class).invoke(d,value));
    }
    static boolean nativeOn(Map<String,String> data){
        return internalBasic(data)&&"0".equals(raw(data,"state"));
    }
    static boolean preferNative(Map<String,String> data){
        return internalBasic(data)&&"1".equals(raw(data,"state"));
    }
    void exitNative(SharedPreferences p)throws Exception{
        Map<String,String> now=sampleDisplay(readProps());
        if(!"0".equals(now.get("CurrentInputSource")))throw new IOException("请切回内置输入后恢复");
        if(!"1".equals(now.get("state"))){
            if(!nativeOn(now))throw new IOException("原厂选项已改变，请先用原厂设置关闭游戏");
            setInternalState(1);
            SystemClock.sleep(900);
            step("核对极米游戏状态","确认原厂游戏已关闭");
            now=sampleDisplay(readProps());
            if(!"1".equals(now.get("state")))throw new IOException("原厂游戏关闭未确认");
        }
        p.edit().remove("native").commit();
    }
    // G0054, DeviceDlp6540. Timing IDs come from dlp.ini, not Android Display.Mode.
    static int timingId(Map<String,String> m){
        int i=num(m.get("currentTimingIdx")),hz=num(m.get("verticalFreq"));
        int w=num(m.get("currentHorizontalRes")),h=num(m.get("currentVerticalRes"));
        if(i==6&&w==3840&&h==2160&&hz==60)return 6;
        if(i==4&&w==1920&&h==1080&&hz==120)return 4;
        if(i==7&&w==1920&&h==1080&&hz==240)return 7;
        return -1;
    }
    static boolean canPreview(Map<String,String> m,String k){
        if(!hardwareVerified(m)||!"0".equals(m.get("CurrentInputSource"))||timingId(m)<0)return false;
        if("Output".equals(k))return "6".equals(m.get("capabilityIdx"))||
            "7".equals(m.get("capabilityIdx"))||
            ((timingId(m)==4||timingId(m)==7)&&"4".equals(m.get("capabilityIdx")));
        return "DlpXPRMode".equals(k)&&timingId(m)==6&&
            ("true".equals(m.get(k))||"false".equals(m.get(k)));
    }
    static String trialText(boolean xpr,int value){
        return xpr?(value==1?"开启 XPR":"关闭 XPR"):(value==6?"4K · 60 Hz":value==4?"1080p · 120 Hz":value==7?"1080p · 240 Hz":"未知时序");
    }
    static int trialValue(Map<String,String> m,boolean xpr){
        if(!xpr)return timingId(m);
        String v=m.get("DlpXPRMode");
        return "true".equals(v)?1:"false".equals(v)?0:-1;
    }
    void previewOutput(String key){
        boolean xpr=key.equals("DlpXPRMode");
        String title=xpr?"XPR 像素位移":"输出时序";
        String help=xpr?"XPR 通过依次移动投影位置增加细节。关闭可能降低清晰度。极米接口会保存配置，回读只能核对配置，无法证明光机动作。":
            "1080p 120 Hz 每次刷新间隔约 8.3 毫秒，空间分辨率低于 4K。串流帧率和实际延迟仍需实测。切换可能影响梯形校正。";
        if(!matched||!canPreview(live,key)){
            infoDialog(title+"   /   暂不可试用",help+"\n\n仅限内置输入，需确认固件及"+(xpr?"4K 60 Hz 时序和有效 XPR 配置。":"能力编号，当前输出须为 4K60、1080p120 或 1080p240。"),false);return;
        }
        int old=trialValue(live,xpr);
        if(xpr){confirmOutput(key,true,old,1-old,help);return;}
        int[] modes={6,4,7};
        String[] use={"3840 × 2160    细节优先","1920 × 1080    高刷新率","1920 × 1080    实验档，待实测"};
        String[] labels=new String[modes.length];
        int selected=0;
        for(int i=0;i<modes.length;i++){
            if(modes[i]==old)selected=i;
            labels[i]=(modes[i]==old?"当前    ":"          ")+trialText(false,modes[i])+"     "+use[i];
        }
        new Panel().setTitle("选择输出时序   /   内置输入")
            .setMessage("这里调整投影输出。Android 和 Moonlight 的帧率取决于各自设置。")
            .setItems(labels,(d,i)->{
                int target=modes[i];
                if(target==old)return;
                String desc=target==6?"恢复本机默认输出，优先保留画面细节。":target==4?help:
                    "!实验档。固件有 240 Hz 切换路径，本机尚未实测。可能黑屏或影响梯形校正。\n刷新间隔约 4.2 毫秒，不保证串流达到 240 帧。";
                confirmOutput(key,false,old,target,desc);
            }).selected(selected).setNegativeButton("取消",null).show();
    }
    void confirmOutput(String key,boolean xpr,int old,int target,String help){
        String title=xpr?"XPR 像素位移":"输出时序";
        if(!xpr)help="|当前输出|"+trialText(false,old)+"\n"+help;
        new Panel().setTitle(title+"   /   "+trialText(xpr,target))
            .setMessage(help+"\n\n!可能短暂黑屏。15 秒内未确认会尝试恢复原值。请勿切换输入或关闭助手，进程退出可能无法恢复。\n本次仅请求此项，极米可能联动其他显示设置。")
            .setNegativeButton("取消",null).setPositiveButton("开始试用",(d,i)->{
                if(!ready()||!active)return;
                beginChange(title,"复查输入源、原值及极米显示接口");
                OutputTrial t=new OutputTrial(key,xpr,old,target);
                outputTrial=t;pool.execute(t);
            }).show();
    }
    OutputTrial outputTrial;
    final class OutputTrial implements Runnable {
        final String key;
        final boolean xpr;
        final int old,target;
        final BlockingQueue<Boolean> answer=new ArrayBlockingQueue<>(1);
        Panel prompt;
        Object dm;
        java.lang.reflect.Method setter;
        OutputTrial(String k,boolean x,int a,int b){key=k;xpr=x;old=a;target=b;}
        void cancel(){
            answer.offer(false);
            if(prompt!=null)prompt.dialog.dismiss();
        }
        boolean internal()throws Exception{
            Object tv=manager("GmTvManager");
            return Integer.valueOf(0).equals(tv.getClass().getMethod("getCurrentInputSource").invoke(tv));
        }
        boolean write(int v)throws Exception{
            if(!internal()||(!xpr&&v!=4&&v!=6&&v!=7))return false;
            if(xpr){setter.invoke(dm,v==1);return true;}
            return Boolean.TRUE.equals(setter.invoke(dm,v));
        }
        boolean verify(int value)throws Exception{
            for(int n=0;n<8;n++){
                SystemClock.sleep(400);
                if(!internal())return false;
                if(xpr){
                    if(Boolean.valueOf(value==1).equals(dm.getClass().getMethod("getDlpXPRMode").invoke(dm)))return true;
                }else{
                    Map<String,String> m=new HashMap<>();
                    info(m,dm,"OutputTimingInfo","currentHorizontalRes currentVerticalRes currentTimingIdx verticalFreq");
                    if(timingId(m)==value)return true;
                }
            }
            return false;
        }
        void ask(){
            if(outputTrial!=this||!active||isDestroyed()||!answer.isEmpty()){cancel();return;}
            if(progress!=null)progress.close();
            prompt=new Panel().setTitle("保留设置？   /   "+trialText(xpr,target))
                .setMessage((xpr?"已核对 XPR 配置。":"已核对输出分辨率与刷新率。")+
                    "请检查清晰度和四角位置。\n\n15 秒内未选择保留，将尝试恢复原值。")
                .setNegativeButton("恢复原值",(d,i)->cancel())
                .setPositiveButton("保留设置",(d,i)->answer.offer(true)).show();
            prompt.dialog.setOnCancelListener(d->cancel());
        }
        public void run(){
            boolean attempted=false,keep=false,restored=false;
            try{
                dm=manager("DisplayManager");
                setter=dm.getClass().getMethod(xpr?"setDlpXPRMode":"setOutputTiming",xpr?boolean.class:int.class);
                Map<String,String> m=sampleDisplay(readProps());
                if(canPreview(m,key)&&trialValue(m,xpr)==old&&answer.isEmpty()&&internal()){
                    step("请求极米显示服务",trialText(xpr,target));
                    attempted=true;
                    if(write(target)){
                        step("核对新设置",xpr?"检查配置回读":"检查时序编号、分辨率和频率");
                        if(verify(target)&&answer.isEmpty()){
                            ui.post(this::ask);
                            keep=Boolean.TRUE.equals(answer.poll(15,TimeUnit.SECONDS))&&verify(target);
                        }
                    }
                }
            }catch(Exception|LinkageError ignored){
                // A failed Binder reply does not prove that the change was rejected.
            }finally{
                if(attempted&&!keep){
                    answer.offer(false);
                    ui.post(()->{
                        if(prompt!=null)prompt.dialog.dismiss();
                        if(active&&!isDestroyed())beginChange("恢复原值",trialText(xpr,old));
                    });
                    try{write(old);restored=verify(old);}catch(Exception|LinkageError ignored){}
                }
                String result=keep?(xpr?"已保留 XPR 配置，光机状态未知":"已保留并核对输出时序"):
                    !attempted?"接口不可用或条件已变化，未试用":restored?"未保留新设置，已核对原值":"未确认恢复，请检查输入源及原厂显示设置";
                boolean warn=!keep&&!restored;
                ui.post(()->{
                    outputTrial=null;busy=false;
                    if(!isDestroyed()&&!isFinishing())refresh(result,warn);
                });
            }
        }
    }
    // Never poll the DLP from the two-second monitor.
    static final String DLP_BACKUP="before.DlpLowLatency";
    private static native long readDlpOnce();
    static final long DLP_NONE=-1L;
    long dlpSample=DLP_NONE;
    String dlpTime="",dlpScope="";
    volatile int dlpEpoch;
    static String dlpContext(Map<String,String> m){
        StringBuilder s=new StringBuilder();
        for(String k:new String[]{"CurrentInputSource","PictureMode","state","GameModeOption","currentTimingIdx","DlpXPRMode"})
            s.append('/').append(raw(m,k));
        return s.toString();
    }
    private static native long changeDlpMode(int expected,int target);
    static boolean validDlp(long v){
        return v==0x14010000L||v==0x14010001L;
    }
    static boolean hardwareVerified(Map<String,String> m){
        return m!=null&&"verified".equals(m.get("Hardware"));
    }
    static boolean dlpSupported(Map<String,String> m){
        if(!hardwareVerified(m)||!"0".equals(m.get("CurrentInputSource")))return false;
        int t=timingId(m);
        return t==6||t==4;
    }
    static boolean dlpEligible(Map<String,String> m,long v){
        return validDlp(v)&&dlpSupported(m);
    }
    static long captureDlp(){
        try{System.loadLibrary("dlpread");return readDlpOnce();}
        catch(LinkageError|SecurityException ex){return 10L<<56;}
    }
    void showDlpSnapshot(long value,String scope){
        dlpSample=value;dlpScope=scope;
        dlpTime=new java.text.SimpleDateFormat("HH:mm:ss",Locale.ROOT).format(new Date());
    }
    static int dlpState(long sample)throws IOException{
        if(!validDlp(sample))throw new IOException("DLP 读数无效，未按关闭处理");
        return (int)(sample&1);
    }
    long setSessionDlp(int target,int epoch)throws IOException{
        if(target!=0&&target!=1)throw new IOException("DLP 原值记录无效");
        if(!active||epoch!=dlpEpoch)throw new IOException("操作界面已离开");
        long actual=captureDlp();
        int old=dlpState(actual);
        if(old==target)return actual;
        if(!active||epoch!=dlpEpoch)throw new IOException("操作界面已离开");
        step(target==1?"开启 DLP 低延迟（实验）":"恢复 DLP 低延迟为关","核对芯片原值，写入一次并回读");
        long r=changeDlpMode(old,target);
        long value=r&~(1L<<48);
        if((r&(1L<<48))==0||!validDlp(value)||(value&1)!=target)
            throw new IOException("DLP 切换未确认，保留原值记录，不自动重试");
        return value;
    }
    void confirmDlpWrite(){
        if(!active||!ready())return;
        long before=dlpSample;
        if(!dlpEligible(live,before)){dlpInfo();return;}
        String context=dlpContext(live);
        int epoch=dlpEpoch;
        String title=(before&1)==0?"开启 DLP 低延迟":"关闭 DLP 低延迟";
        new Panel().setTitle(title+"   /   实验")
            .setMessage("|当前硬件读数|"+dlpLabel(before)+"  ·  "+dlpTime+
                "\n只改 TI 6540 低延迟位，不同步极米菜单或 KST 缓存。原厂后续操作可能覆盖它。"+
                "\n\n!1080p120 已验证开关回读。4K60 写入尚未实测。可能短暂黑屏，不改梯形校正。"+
                (session().contains(DLP_BACKUP)?"\n\n关闭串流模式时仍会恢复到联动前的 DLP 状态。":"\n\n写前复查原值，写后回读。不会自动重试。"))
            .setNegativeButton("取消",null)
            .setNeutralButton("硬件详情",(d,i)->dlpInfo())
            .setPositiveButton("确认"+((before&1)==0?"开启":"关闭"),(d,i)->{
                if(!active||!ready()||epoch!=dlpEpoch)return;
                if(before!=dlpSample||!dlpEligible(live,before)||!context.equals(dlpContext(live))){
                    note("显示配置已变化，请重新读取",true);return;
                }
                dlpSample=DLP_NONE;syncDlp(live);
                beginChange(title,"检查输入源、时序和原厂配置");
                pool.execute(()->{
                    long result=DLP_NONE;
                    try{
                        Map<String,String> now=sampleDisplay(readProps());
                        if(dlpEligible(now,before)&&context.equals(dlpContext(now))&&epoch==dlpEpoch){
                            step("核对并切换低延迟","原值一致才写入一次，然后查询芯片状态");
                            int old=(int)(before&1);
                            result=changeDlpMode(old,1-old);
                        }
                    }catch(Exception|LinkageError ex){result=10L<<56;}
                    long reply=result;
                    ui.post(()->{
                        busy=false;
                        if(isDestroyed()||isFinishing())return;
                        if(!active||epoch!=dlpEpoch){
                            if(progress!=null)progress.close();
                            if(active)refresh("已离开操作界面，请重新读取 DLP",true);
                            return;
                        }
                        boolean attempted=reply!=DLP_NONE&&(reply&(1L<<48))!=0;
                        long value=reply&~(1L<<48);
                        boolean verified=attempted&&validDlp(value);
                        boolean ok=verified&&value==(before^1L);
                        if(verified){
                            showDlpSnapshot(value,context);
                        }
                        String msg=ok?"芯片回读已确认 · DLP 低延迟"+dlpLabel(value):
                            verified?"回读仍为"+dlpLabel(value)+"，没有重试":
                            attempted?"已尝试写入，状态未确认。请重新读取，勿重复写入":
                            "未写入。原值、时序或通信未通过检查，请重新读取";
                        refresh(msg,!ok);
                    });
                });
            }).show();
    }
    static String dlpLabel(long r){
        if(r==DLP_NONE)return "未读取";
        int stage=(int)(r>>>56);
        if(validDlp(r))return (r&255)==1?"开":"关";
        if(stage==5||stage==0)return "未知";
        if((stage==8||stage==9)&&(int)r==0)return "未就绪";
        return "读取失败";
    }
    static String dlpDetail(long r){
        if(r==DLP_NONE)return "按「读取一次」查询 TI 6540。支持内置 4K60 和 1080p120。";
        int stage=(int)(r>>>56);
        if(stage==0||stage==5){
            String hex=String.format(Locale.ROOT,"%02X %02X %02X %02X",(r>>>24)&255,(r>>>16)&255,(r>>>8)&255,r&255);
            return "|原始回包|"+hex+"\n"+(validDlp(r)?"第四字节表示低延迟状态。读数仅代表采样时刻。":
                (r&0x80000000L)!=0?"!芯片忙，未取得状态。":(r&0x40000000L)!=0?"!芯片返回错误。":"!回包格式异常，未确认状态。");
        }
        String[] steps={"","打开 I²C","获取总线句柄","发送查询头","读取数据","核对回包","打开 GPIO","获取就绪引脚","查询前等待就绪","回读前等待就绪","加载读取模块"};
        String name=stage<steps.length?steps[stage]:"读取";
        return "!"+name+"未成功"+((int)r!=0?(((r>>>55)&1)!=0?" · errno ":" · 返回码 ")+(int)r:"")+"。无法判断开关。";
    }
    void syncDlp(Map<String,String> m){
        if(m==null)return;
        if(!hardwareVerified(m)){
            dlpSample=DLP_NONE;
            for(String k:new String[]{"DlpRead","DlpDelay","DlpWrite"})m.put(k,"未验证，跳过");
            return;
        }
        if(!dlpScope.equals(dlpContext(m)))dlpSample=DLP_NONE;
        String value=dlpLabel(dlpSample)+(dlpSample==DLP_NONE?"":"  ·  "+dlpTime);
        m.put("DlpRead",value);m.put("DlpDelay",value);
        m.put("DlpWrite",dlpEligible(m,dlpSample)?"实验 · 单独切换":"需内置 4K60 或 1080p120 和有效读数");
    }
    void dlpInfo(){
        if(!matched){note("当前设备未验证，DLP 硬件读写不可用",true);return;}
        if(busy){note("正在读取，请稍候",false);return;}
        String x=raw(live,"DlpXPRMode");
        String body="|低延迟硬件快照|"+dlpLabel(dlpSample)+(dlpSample==DLP_NONE?"":"   "+dlpTime)+"\n"+
            dlpDetail(dlpSample)+"\n\n|原厂游戏选项|"+display("GameModeOption",raw(live,"GameModeOption"))+
            "\n|输出时序|"+display("Output",raw(live,"Output"))+
            "\n|XPR 配置|"+display("DlpXPRMode",x)+"\n|KST 游戏缓存|未接通"+
            "\n\n读取会发送固定查询头，不改设置。请在画面稳定时读取，避免同时切换输入或画质。";
        if(validDlp(dlpSample)&&!dlpEligible(live,dlpSample))body+="\n!实验切换仅限内置 4K60 或 1080p120。";
        Panel box=new Panel().setTitle("DLP 低延迟   /   硬件诊断").setMessage(body)
            .setNegativeButton("返回",null).setNeutralButton("原厂联动",(d,i)->dlpFactoryInfo());
        if(matched&&live!=null)box.setPositiveButton("读取一次",(d,i)->sampleDlpOnce());
        if(matched&&dlpEligible(live,dlpSample))
            box.action(4,(dlpSample&1)==0?"实验开启":"实验关闭",(d,i)->confirmDlpWrite());
        box.show();
        if(box.getButton(-1)!=null&&dlpSample==DLP_NONE)box.getButton(-1).requestFocus();
    }
    void sampleDlpOnce(){
        if(!matched||!active||!ready()||live==null)return;
        int epoch=dlpEpoch;
        String context=dlpContext(live);
        busy=true;
        note("正在读取 TI 6540 硬件状态…",false);
        pool.execute(()->{
            long result=epoch==dlpEpoch?captureDlp():DLP_NONE;
            ui.post(()->{
                busy=false;
                if(epoch!=dlpEpoch||!active||isDestroyed()||isFinishing()){
                    if(active&&!isDestroyed()&&!isFinishing())refresh();
                    return;
                }
                showDlpSnapshot(result,context);syncDlp(live);
                note("DLP 低延迟   ·   "+dlpLabel(dlpSample),result>>>56!=0);
                if(page==5)paintStudio();else if(page==0)paintReadings();
                dlpInfo();
            });
        });
    }
    void dlpFactoryInfo(){
        Map<String,String> before=live;
        int src=num(raw(before,"CurrentInputSource")),state=num(raw(before,"state"));
        String source=display("CurrentInputSource",raw(before,"CurrentInputSource"));
        String mode=state==1?"关":state==0?display("GameModeOption",raw(before,"GameModeOption")):"未知";
        boolean hdmi=src>=1&&src<=3;
        String body="当前输入  "+source+"       原厂游戏模式  "+mode+"\n\n"+
            (src==0?"内置应用进入游戏画质时，固件会跳过这条 DLP 路径。此处不能给 Moonlight 单独开启 DLP 低延迟。":
            "极米会按信号源和画质决定是否联动 DLP。切换后请回到诊断页重新读取芯片。")+
            "\n\nG0054 的梯形模块会把游戏请求转给 TI 6540。两者共用原厂入口。单独试用输出时序或 XPR 不等同于开启极速。";
        Panel box=new Panel().setTitle("原厂联动   /   KST 与 DLP")
            .setMessage(body).setNeutralButton("打开极米设置",(d,n)->factory()).setPositiveButton("知道了",null);
        if(matched&&hdmi&&(state==0||state==1)&&num(raw(before,"GameModeOption"))>=0)
            box.setNegativeButton(state==1?"请求原厂极速":"退出原厂游戏",(d,n)->requestFactoryGame(before,state==1));
        if(matched&&hdmi&&state==0&&"1".equals(raw(before,"GameModeOption")))
            box.setNeutralButton("请求原厂极速",(d,n)->requestFactoryGame(before,true));
        if(!hdmi)box.setNegativeButton("查看输出",(d,n)->{tab=5;go(5);});
        Panel dialog=box.show();
        dialog.getButton(-1).setFocusableInTouchMode(true);dialog.getButton(-1).requestFocus();
    }
    // G0054 has separate state and option flags. Only GMPF changes modes.
    void requestFactoryGame(Map<String,String> before,boolean enable){
        if(!ready())return;
        Panel d=new Panel().setTitle("HDMI 原厂游戏联动   /   实验")
            .setMessage((enable?"将原厂游戏选项设为极速并请求开启。选项会保存，退出时仍可能保留。":"将请求关闭当前原厂游戏模式，保留原厂选项。")+
                "\n\n可能黑屏、改变画质或影响梯形。助手不会额外执行原厂菜单中的校正重置。请先记录坐标。无法确认 DLP 硬件是否生效。")
            .setNegativeButton("取消",null).setPositiveButton("确认请求",(a,b)->{
                if(!ready())return;
                beginChange(enable?"请求原厂极速游戏":"退出原厂游戏","检查 HDMI 输入和原厂游戏选项");
                pool.execute(()->{
                    String result;boolean error=true;
                    try{
                        Map<String,String> now=sampleDisplay(readProps());
                        int src=num(now.get("CurrentInputSource"));
                        if(src<1||src>3)throw new IOException("仅支持已识别的 HDMI 输入");
                        for(String k:new String[]{"CurrentInputSource","state","GameModeOption","PictureMode"})
                            if(before.get(k)==null||!before.get(k).equals(now.get(k)))throw new IOException("输入或画质已变化，未请求");
                        Object dm=manager("DisplayManager");
                        java.lang.reflect.Method state=dm.getClass().getMethod("setGameModeState",int.class);
                        step(enable?"请求原厂极速档":"请求关闭原厂游戏","等待极米处理 HDMI 游戏选项");
                        if(enable&&!Boolean.TRUE.equals(dm.getClass().getMethod("setGameModeOption",int.class).invoke(dm,2)))
                            throw new IOException("原厂未确认极速选项，请核对设置");
                        if(!Objects.equals(manager("GmTvManager").getClass().getMethod("getCurrentInputSource").invoke(manager("GmTvManager")),src)
                            ||!Boolean.TRUE.equals(state.invoke(dm,enable?0:1)))throw new IOException("状态未确认，请核对原厂选项");
                        SystemClock.sleep(700);
                        step("核对原厂游戏选项","确认输入源和游戏状态，硬件快照需单独读取");
                        Map<String,String> after=sampleDisplay(readProps());
                        if(!now.get("CurrentInputSource").equals(after.get("CurrentInputSource"))||
                            !(enable?"0":"1").equals(after.get("state"))||enable&&!"2".equals(after.get("GameModeOption")))
                            throw new IOException("原厂回读不一致，请检查极米设置");
                        error=false;result="原厂状态已确认 · "+after.getOrDefault("Output","时序未知")+" · DLP 开关未知";
                    }catch(IOException e){result=e.getMessage();}
                    catch(Exception|LinkageError e){result="接口未确认，请核对原厂选项与游戏状态";}
                    String msg=result;boolean warn=error;
                    ui.post(()->{busy=false;if(!isDestroyed())refresh(msg,warn);});
                });
            }).show();
        d.getButton(-2).requestFocus();
    }
    // Persist only changed values. An interrupted session can be restored after restart.
    static final int[] ORDER={2,0,1};
    boolean meets(int i,String value){
        return GOAL[i].equals(value)||(i==2&&"".equals(value));
    }
    // G0054 tbl_PicMode_Setting, input 0, lumens 0..4, picture mode 4.
    // Only include fields with paired getters and setters.
    static final String[] PQ={"Brightness","Contrast","Saturation","Sharpness","3DNR","ColorTemperature","MemcLevel","UcdLevel","TvGammaLevel"};
    static final String[] GAME_PQ={"50","50","55","30","0","1","0","0","4"};
    static final String[] PQ_NAMES={"亮度","对比度","饱和度","锐度","3D 降噪","色温","运动补偿","UCD","Gamma"};
    static boolean canPreset(Map<String,String> m){
        int light=num(raw(m,"DlpLumensMode"));
        return "0".equals(raw(m,"CurrentInputSource"))&&light>=0&&light<=4&&
            Arrays.asList("1","3","10").contains(raw(m,"PictureMode"));
    }
    Map<String,String> switchProfile(Map<String,String> m,String target)throws Exception{
        if(!canPreset(m)||!Arrays.asList("1","3","10").contains(target))throw new IOException("当前图像模式无法自动切换");
        Object tv=manager("GmTvManager");
        Map<String,String> check=new HashMap<>();
        readValue(check,tv,"CurrentInputSource",null);
        readValue(check,tv,"PictureMode",0);
        readValue(check,manager("DisplayManager"),"DlpLumensMode",null);
        if(!scope(m,"PQ").equals(scope(check,"PQ")))throw new IOException("输入或画质已变化");
        if(!target.equals(m.get("PictureMode"))){
            step("切换到"+profileLabel(target),"等待极米加载图像模式");
            if(!Boolean.TRUE.equals(tv.getClass().getMethod("setPictureMode",int.class,int.class).invoke(tv,0,num(target))))
                throw new IOException("原厂未确认画质切换");
            SystemClock.sleep(800);
        }
        step("核对"+profileLabel(target)+"画质","检查图像模式、输入源和亮度档");
        Map<String,String> actual=sampleDisplay(readProps());
        if(!canPreset(actual)||!target.equals(actual.get("PictureMode"))||!m.get("DlpLumensMode").equals(actual.get("DlpLumensMode")))
            throw new IOException("画质切换回读不符");
        return actual;
    }
    void restorePreset(SharedPreferences p)throws Exception{
        if(!p.contains("profile"))return;
        Map<String,String> current=sampleDisplay(readProps());
        String original=p.getString("profile","");
        if(!canPreset(current)||!p.getString("light","").equals(current.get("DlpLumensMode")))
            throw new IOException("请切回原内置输入及亮度档");
        if(!"3".equals(current.get("PictureMode"))){
            for(String k:PQ)if(p.contains("changed."+k))throw new IOException("请先切回自定义模式再恢复");
            return;
        }
        for(int i=PQ.length-1;i>=0;i--){
            String k=PQ[i];if(!p.contains("changed."+k))continue;
            if(!editable(current,k))throw new IOException(PQ_NAMES[i]+"暂不可读");
            if(GAME_PQ[i].equals(current.get(k)))writeOne(current,k,p.getString("save."+k,null));
            p.edit().remove("changed."+k).commit();
        }
        switchProfile(current,original);
    }
    static final String[] EFFECT_KEYS={"MemcLevel","3DNR","UcdLevel","Sharpness","Saturation","Brightness","Contrast","ColorTemperature","TvGammaLevel"};
    static final String[] EFFECT_LABELS={"运动补偿","降噪","UCD","锐度","饱和度","亮度","对比度","色温","Gamma"};
    static final String[] AI_RESULT={"0","0","0","30","55"};
    String effectValue(int n,String value){
        if(value==null)return "—";
        return n<2&&num(value)>=0&&num(value)<4?LEVEL[num(value)]:value;
    }
    String effects(Map<String,String> data,boolean preview){
        SharedPreferences prefs=session();
        StringBuilder msg=new StringBuilder();
        boolean compare=!preview&&prefs.contains("before.MemcLevel");
        for(int i=0;i<(preview?5:EFFECT_KEYS.length);i++){
            String key=EFFECT_KEYS[i],now=raw(data,key);
            String from=effectValue(i,compare?prefs.getString("before."+key,null):now);
            String to=effectValue(i,preview?AI_RESULT[i]:now);
            if(i==0||i==2||i==4||i==6||i==8)msg.append("|");
            msg.append(EFFECT_LABELS[i]).append("  ").append(from);
            if(!from.equals(to))msg.append("  →  ").append(to);
            msg.append(i%2==1||i==(preview?4:8)?"\n":"|");
        }
        return msg.toString();
    }
    static String gameStateLabel(Map<String,String> m){
        String state=raw(m,"state");
        return "1".equals(state)?"关闭（1）":"0".equals(state)?"打开（0）":"未知";
    }
    // G0054 tbl_PicMode_Setting. This is a profile lookup, never a hardware read.
    static String pqFlag(Map<String,String> m){
        int light=num(raw(m,"DlpLumensMode")),mode=num(raw(m,"PictureMode"));
        if(!"0".equals(raw(m,"CurrentInputSource"))||light<0||light>4)return "未知";
        if(nativeOn(m))return "1  ·  原厂游戏预设";
        if(!"1".equals(raw(m,"state"))||mode<0||mode>23)return "未知";
        return mode==4?"1  ·  模式 4 预设":"0  ·  模式 "+mode+" 预设";
    }
    private static native long readHd0();
    private static boolean hdLoaded;
    TextView driverSummary;
    static String hdError(int code){
        return code>=128?"errno "+(code-128):"返回码 "+code;
    }
    static String hdValue(int word,boolean game){
        int rc=word>>>8,v=word&255;
        if(rc!=0)return hdError(rc);
        if(v>(game?1:4))return "读数无效";
        return (game?(v==1?"开":"关"):LEVEL[v])+" · "+v;
    }
    void sampleHd0(Map<String,String> m){
        String h="不可用",g="—",motion="—";
        if(FW.equals(Build.FINGERPRINT)&&"Product_gaiyaSE".equals(Build.PRODUCT)){
            try{
                if(!hdLoaded){System.loadLibrary("hd0");hdLoaded=true;}
                long packed=readHd0();
                m.put("HdSnapshot",Long.toString(packed));
                if((int)packed==0){
                    h=((packed>>>56)==1?"设备":"句柄")+"  "+hdError((int)(packed>>>48)&255);
                }else{
                    h=String.format(Locale.ROOT,"0x%08X",(int)packed);
                    g=hdValue((int)(packed>>>32)&65535,true);
                    motion=hdValue((int)(packed>>>48),false);
                }
            }catch(LinkageError|SecurityException e){h="模块不可用";}
        }
        m.put("HD0",h);m.put("Param9",g);m.put("Param12",motion);
        m.put("PQGame",g+"  /  "+pqFlag(m));
    }
    void paintHd0(){
        if(driverSummary==null)return;
        if(live==null){driverSummary.setText("等待读取显示驱动");return;}
        String h=live.getOrDefault("HD0","未知");
        if(pqVideoStatus!=null)pqVideoStatus.setText("PQ 游戏标志  "+live.get("Param9")+"     插帧  "+live.get("Param12"));
        driverSummary.setText(h.startsWith("0x")?"HD0    游戏  "+live.get("Param9")+"     插帧  "+live.get("Param12"):"HD0    "+h);
    }
    private static native int setHd0Game(long snapshot,int target);
    static long hdSnapshot(Map<String,String> m){
        if(!hardwareVerified(m)||!"0".equals(m.get("CurrentInputSource")))return 0;
        long v=Long.parseLong(m.getOrDefault("HdSnapshot","0"));
        return (int)v!=0&&((v>>>32)&65535)<=1&&(v>>>48)<=4?v:0;
    }
    static boolean sameHdContext(Map<String,String> a,Map<String,String> b){
        return b!=null&&scope(a,"PQ").equals(scope(b,"PQ"))&&Objects.equals(a.get("state"),b.get("state"));
    }
    void writeGameFlag(Map<String,String> before,int target){
        long old=hdSnapshot(before);
        if(busy||!matched||old==0||!active)return;
        boolean repeat=((old>>>32)&1)==target;
        String action=target==1?"开启":"关闭";
        beginChange(action+" PQ 游戏标志","检查内置输入、显示窗口和运动补偿");
        pool.execute(()->{
            String result;
            boolean warn=true;
            try{
                Map<String,String> check=sampleDisplay(readProps());
                if(!sameHdContext(before,check)||old!=hdSnapshot(check)||!active)
                    throw new IOException("画质或窗口状态已变化，未写入，请重新确认");
                step(action+"显示驱动游戏标志","只写 HD0 参数 9，不修改极米菜单和解码配置");
                int rc=setHd0Game(old,target);
                if(rc!=0)throw new IOException(rc<0?"窗口或读数已变化，未写入":"驱动写入失败 · "+hdError(rc));
                long first=readHd0();
                step("复查游戏标志与插帧档位","等待显示驱动更新，检查原厂是否覆盖");
                SystemClock.sleep(1400);
                Map<String,String> after=sampleDisplay(readProps());
                long now=hdSnapshot(after);
                if(!sameHdContext(before,after)||(int)now!=(int)old)
                    throw new IOException("写入后窗口、画质或读数变化，请检查当前状态");
                if(((now>>>32)&65535)!=target)
                    throw new IOException((((int)first==(int)old&&((first>>>32)&65535)==target)?"写入后一度生效，随后变回原值":"驱动已收请求，回读未变。可能等视频窗口生效，可明确发送关闭")+"。当前插帧 "+after.get("Param12"));
                warn=false;
                result=(repeat?"已重发请求，读数仍为":"PQ 已")+action+"  ·  插帧 "+before.get("Param12")+((old>>>48)==(now>>>48)?"（未变）":" → "+after.get("Param12"));
            }catch(IOException e){result=e.getMessage();}
            catch(Exception|LinkageError e){result="无法确认显示驱动状态，请核对首页读数";}
            String msg=result;boolean error=warn;
            ui.post(()->{busy=false;if(!isDestroyed())refresh(msg,error);});
        });
    }
    private static native int restoreHd0Motion(long snapshot,int level);
    int restoreLevel(Map<String,String> data){
        long snap=hdSnapshot(data);
        int level=num(raw(data,"MemcLevel"));
        return snap!=0&&(snap>>>32)==0&&level>=1&&level<=3?level:0;
    }
    void recoverMotion(Map<String,String> before){
        int level=restoreLevel(before);
        if(level==0||busy||!matched)return;
        new Panel().setTitle("恢复插帧   /   "+profileName(before))
            .setMessage("|极米运动补偿设置|"+LEVEL[level]+"\n|驱动插帧档位|关 → "+LEVEL[level]+
                "\n只恢复驱动参数 12，不调整游戏标志和原厂菜单。\n!插帧可能增加操作延迟。")
            .setNegativeButton("取消",null).setPositiveButton("恢复"+LEVEL[level]+"档",(d,i)->{
                if(busy||!active||!matched)return;
                beginChange("恢复插帧","核对极米设置和 HD0 窗口");
                pool.execute(()->{
                    String result;boolean warn=true;
                    try{
                        long old=hdSnapshot(before);
                        Map<String,String> check=sampleDisplay(readProps());
                        if(!sameHdContext(before,check)||old!=hdSnapshot(check)||restoreLevel(check)!=level||!active)
                            throw new IOException("配置有变化，请重新确认");
                        step("恢复驱动插帧档位","恢复至原厂设置的"+LEVEL[level]+"档");
                        int rc=restoreHd0Motion(old,level);
                        if(rc!=0)throw new IOException(rc<0?"窗口或读数已变化":"恢复失败 · "+hdError(rc));
                        step("核对插帧和游戏标志","等待驱动更新");
                        SystemClock.sleep(1200);
                        Map<String,String> after=sampleDisplay(readProps());
                        if(!sameHdContext(before,after)||hdSnapshot(after)!=(old|((long)level<<48)))
                            throw new IOException("未确认插帧恢复，请检查首页读数");
                        result="已恢复插帧"+LEVEL[level]+"档，PQ 游戏标志仍为关";warn=false;
                    }catch(IOException e){result=e.getMessage();}
                    catch(Exception|LinkageError e){result="无法核对恢复结果";}
                    String msg=result;boolean error=warn;
                    ui.post(()->{busy=false;if(!isDestroyed())refresh(msg,error);});
                });
            }).show();
    }
    Dialog pqVideo;
    TextView pqVideoStatus;
    void testVideo(){
        if(busy||!active||pqVideo!=null)return;
        Panel box=new Panel();
        Dialog d=box.dialog;
        Window w=d.getWindow();
        w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        w.getDecorView().setSystemUiVisibility(5894);
        LinearLayout card=layout(null,false,0,0);
        card.setBackground(shape(PANEL,16));card.setPadding(px(22),px(14),px(22),px(18));
        text(card,"视频窗口验证   ·   系统短片（静音）",19,WHITE,480,36);
        VideoView video=new VideoView(this);
        card.addView(video,px(480),px(270));
        pqVideoStatus=text(card,"正在读取显示驱动",16,GREEN,480,40);
        LinearLayout row=layout(card,true,480,42);row.setGravity(Gravity.END);
        Button end=box.choice(row,"结束播放",136,-2,null);gap(row,12);
        Button adjust=box.choice(row,"调整 PQ 标志",168,-1,null);
        adjust.setOnClickListener(v->{if(!busy)displayFlags();});
        d.setOnDismissListener(x->{video.stopPlayback();pqVideo=null;pqVideoStatus=null;});
        d.setContentView(card);pqVideo=d;d.show();w.setLayout(px(524),-2);end.requestFocus();
        video.setOnErrorListener((mp,a,b)->{d.dismiss();note("无法播放系统短片",true);return true;});
        video.setOnPreparedListener(mp->{mp.setVolume(0f,0f);mp.setLooping(true);if(d.isShowing())video.start();});
        video.setVideoPath("/system/media/smartcurtain.mp4");
    }
    void displayFlags(){
        if(!matched){note("当前设备未验证，HD0 驱动读写不可用",true);return;}
        if(live==null){note("暂时无法读取画质",true);return;}
        Map<String,String> before=live;
        long old=hdSnapshot(before);
        boolean can=matched&&old!=0;
        int target=1-(int)((old>>>32)&1);
        String info="|MI_DISP_HD0  ·  显示窗口|"+live.get("HD0")+"\n"+
            "|游戏标志  ·  驱动参数 9|"+live.get("Param9")+"\n"+
            "|插帧档位  ·  驱动参数 12|"+live.get("Param12")+"\n"+
            "|PQ 出厂表  ·  推算|"+pqFlag(live)+"\n"+
            (can?"只写显示标志。无视频时请求可能延后生效，可重发当前值。\n!开启可能关闭插帧，关回去不一定恢复。切换画质或输入源可能覆盖本次设置。":"仅内置输入且两个参数均读取成功时可调。");
        Panel panel=new Panel().setTitle("PQ 游戏标志   /   "+profileName(before)).setMessage(info);
        if(can){
            if(restoreLevel(before)>0)panel.action(5,"恢复插帧",(d,i)->recoverMotion(before));
            if(pqVideo==null)panel.action(4,"静音试播",(d,i)->testVideo());
            panel.setNeutralButton(target==1?"重发关闭":"重发开启",(d,i)->writeGameFlag(before,1-target))
                .setNegativeButton("取消",null).setPositiveButton(target==1?"开启":"关闭",(d,i)->writeGameFlag(before,target));
        }
        else panel.setPositiveButton("知道了",null);
        panel.show();
    }
    void linkage(){
        if(live==null){note("暂时无法读取配置",true);return;}
        String tunnel=live.get("DisableTunnel"),game=live.get("VDEC");
        boolean blocked="1".equals(tunnel)||"true".equalsIgnoreCase(tunnel);
        String detail=blocked?"配置禁止内部通道":!valid(tunnel)?"禁用位未知":
            "1".equals(game)?"解码器进入游戏模式时会尝试启用":"未禁止，是否使用由播放器和解码器决定";
        String info="|极米 HDMI 游戏模式  "+gameStateLabel(live)+"|"+(customOn(live)?"助手游戏模式  开":"图像模式  "+profileName(live))+"\n"+
            (session().contains("before.MemcLevel")?"#开启前 → 当前   ·   相同值只列一次":"#当前画质读数")+"\n"+effects(live,false)+
            "|MStar 游戏解码  "+quickLabel(1,game)+"|独立低延迟  "+quickLabel(0,live.get("LowLatency"))+"\n"+
            "|DLP 低延迟（实验）|"+dlpLabel(dlpSample)+(session().contains(DLP_BACKUP)?"  ·  原值"+(session().getInt(DLP_BACKUP,-1)==1?"开":"关"):"")+"\n"+
            ("1".equals(game)?decoderPlan(live):"内部通道   ·   "+detail+"。实际通道未回读。");
        new Panel().setTitle("联动详情   /   本次读取").setMessage(info)
            .setPositiveButton("知道了",null).show();
    }
    SharedPreferences custom(){return settings("customSession");}
    SharedPreferences gameValues(){return settings("gameValues");}
    boolean customSaved(){return custom().contains("profile");}
    boolean customOn(Map<String,String> m){
        return custom().getBoolean("ready",false)&&preferNative(m)&&"3".equals(raw(m,"PictureMode"))
            &&custom().getString("light","").equals(raw(m,"DlpLumensMode"));
    }
    String targetPQ(int i){
        return gameValues().getString(PQ[i],GAME_PQ[i]);
    }
    SharedPreferences records(String k){
        return picture(k)&&customSaved()?settings("gameHistory"):history();
    }
    void enterCustom(Map<String,String> now)throws Exception{
        SharedPreferences p=custom();
        if(customSaved()||!canPreset(now)||!(nativeOn(now)||preferNative(now)))throw new IOException("当前画质不能切换");
        if(!p.edit().clear().putString("profile",now.get("PictureMode")).putString("light",now.get("DlpLumensMode"))
            .putBoolean("prior",nativeOn(now)).commit())throw new IOException("无法记录原画质");
        try{
            if(nativeOn(now))requestOrdinary(false);
            Map<String,String> base=sampleDisplay(readProps());
            if(!preferNative(base)||!scope(now,"PQ").equals(scope(base,"PQ")))throw new IOException("退出原厂游戏后画质变化");
            base=switchProfile(base,"3");
            if(!preferNative(base))throw new IOException("原厂游戏仍在接管");
            step("备份自定义画质","保存运动补偿、降噪等 "+PQ.length+" 项原值");
            SharedPreferences.Editor backup=p.edit();
            for(String k:PQ){
                if(!editable(base,k))throw new IOException("无法备份 "+k);
                backup.putString("save."+k,base.get(k));
            }
            if(!backup.putBoolean("backed",true).commit())throw new IOException("无法备份自定义画质");
            for(int i=0;i<PQ.length;i++){
                String k=PQ[i],v=targetPQ(i);
                step("应用游戏画质   "+(i+1)+" / "+PQ.length,PQ_NAMES[i]+"    "+display(k,base.get(k))+" → "+display(k,v));
                if(!v.equals(base.get(k))){
                    try{writeOne(base,k,v);}catch(Exception e){throw new IOException(PQ_NAMES[i]+"写入未确认");}
                }
            }
            step("核对助手游戏模式","重新读取并比对全部 "+PQ.length+" 项游戏画质参数");
            Map<String,String> actual=sampleDisplay(readProps());
            if(!preferNative(actual)||!scope(base,"PQ").equals(scope(actual,"PQ")))throw new IOException("画质已变化");
            for(int i=0;i<PQ.length;i++)if(!targetPQ(i).equals(actual.get(PQ[i])))throw new IOException(PQ_NAMES[i]+"未生效");
            if(!p.edit().putBoolean("ready",true).commit())throw new IOException("无法保存游戏状态");
        }catch(Exception|LinkageError e){
            step("切换未完成，正在恢复","根据备份还原切换前的画质");
            try{leaveCustom(p.getBoolean("prior",false));}
            catch(Exception|LinkageError ignored){throw new IOException("切换中断，备份保留，请点游戏模式恢复");}
            throw new IOException((e instanceof IOException?e.getMessage():"原厂接口未确认")+"，已恢复原画质");
        }
    }
    void leaveCustom(boolean enableNative)throws Exception{
        SharedPreferences p=custom();
        if(!customSaved())return;
        step("退出助手游戏模式","对照自定义画质备份和当前亮度档");
        Map<String,String> m=sampleDisplay(readProps());
        if(!canPreset(m)||!p.getString("light","").equals(m.get("DlpLumensMode"))||!(nativeOn(m)||preferNative(m)))
            throw new IOException("请切回内置输入、普通游戏选项和原亮度档后恢复");
        String original=p.getString("profile","");
        if(!p.edit().putBoolean("ready",false).commit())throw new IOException("无法记录恢复进度");
        if(nativeOn(m)&&p.getBoolean("backed",false)){
            requestOrdinary(false);m=sampleDisplay(readProps());
        }
        if(p.getBoolean("backed",false)){
            m=switchProfile(m,"3");
            if(!preferNative(m))throw new IOException("请退出原厂游戏再恢复");
            for(int i=0;i<PQ.length;i++){
                String k=PQ[i],v=p.getString("save."+k,null);
                if(v==null)throw new IOException("缺少原值 "+k);
                step("恢复自定义画质   "+(i+1)+" / "+PQ.length,PQ_NAMES[i]+"    "+display(k,m.get(k))+" → "+display(k,v));
                if(!v.equals(m.get(k)))writeOne(m,k,v);
            }
            step("核对恢复结果","逐项比对自定义画质和原始备份");
            m=sampleDisplay(readProps());
            for(String k:PQ)if(!p.getString("save."+k,"").equals(m.get(k)))throw new IOException("恢复未确认 "+k);
            if(!p.edit().putBoolean("backed",false).commit())throw new IOException("恢复进度未保存");
        }
        if(!original.equals(m.get("PictureMode")))m=switchProfile(m,original);
        if(nativeOn(m)!=enableNative)requestOrdinary(enableNative);
        settings("gameHistory").edit().clear().commit();
        if(!p.edit().clear().commit())throw new IOException("请再次确认恢复");
    }
    void modePicker(){
        if(!ready()||live==null)return;
        final int selected=customOn(live)?1:nativeOn(live)?0:preferNative(live)&&!customSaved()?2:-1;
        String[] choices={"极米 HDMI 游戏模式     串流默认，锁定插帧和降噪",
                          matched?"助手游戏模式                  可单独调整运动补偿和 3D 降噪":"助手游戏模式                  仅已验证的 H6 可用",
                          "关闭                                 退出游戏画质，保留解码设置"};
        for(int i=0;i<choices.length;i++)choices[i]=(i==selected?"●    ":"○    ")+choices[i];
        String current=selected==0?"极米 HDMI 游戏模式":selected==1?"助手游戏模式":selected==2?"关闭":customSaved()?"待恢复":"暂不可调";
        new Panel().setTitle("游戏模式   /   当前  "+current)
            .setMessage(!matched?"原厂接口未经验证。切换后请核对画质，MStar 解码设置保持不变。":customSaved()&&!customOn(live)?"!助手画质待恢复，请选关闭以恢复备份。":"原厂 PQ 游戏预设为 1，助手为 0。切换画质可能覆盖抗锯齿，保留 MStar 解码设置。")
            .setItems(choices,(d,n)->{
                if(n==selected){note("已是当前模式",false);return;}
                if(!ready())return;
                if(n==1){
                    if(!matched){note("助手预设仅适用于已验证的 H6，请单独调整画质",true);return;}
                    if(customSaved()){note("请先选关闭以恢复备份",true);return;}
                    customPreview(false);
                }else if(customSaved())customPreview(n==0);
                else if(n==0?preferNative(live):nativeOn(live))forcePreview();
                else note("请核对内置输入及原厂普通游戏选项",true);
            }).selected(selected<0?2:selected).setNegativeButton("取消",null).show();
    }
    void customPreview(boolean selectFactory){
        if(!ready()||live==null)return;
        Map<String,String> before=live;
        boolean exiting=customSaved();
        if(!exiting&&(!canPreset(before)||!(nativeOn(before)||preferNative(before))||session().contains("profile"))){
            note("需要内置输入及普通游戏选项，请先恢复旧版预设",true);return;
        }
        boolean back=selectFactory;
        String msg=exiting?"|游戏模式|关闭并恢复自定义画质\n|极米 HDMI 游戏模式|"+(back?"开启":"保持关闭")+
            "\n助手内调整的档位留给下次游戏使用。":
            "|极米 HDMI 游戏模式|"+(nativeOn(before)?"关闭":"保持关闭")+"\n|游戏模式|启用自定义画质\n"+
            "|运动补偿  "+quickLabel(4,targetPQ(6))+"|3D 降噪  "+quickLabel(5,targetPQ(4))+"\n"+
            "先备份自定义画质，再套用游戏预设和上次调整。可随时调整运动补偿和降噪。\n!插帧可能明显增加操作延迟，强降噪可能拖影。";
        new Panel().setTitle(exiting?(back?"切换到极米 HDMI 游戏模式":"关闭游戏模式"):"切换到助手游戏模式").setMessage(msg+"\nMStar 解码设置保持不变。")
            .setNegativeButton("取消",null).setPositiveButton(exiting&&!back?"关闭并恢复":"切换",(a,b)->{
                if(!ready())return;
                beginChange(exiting?(back?"切换到极米 HDMI 游戏模式":"关闭游戏模式"):"切换到助手游戏模式","检查输入源、图像模式和原厂游戏状态");
                pool.execute(()->{
                    String msgOut;boolean error=false;
                    try{
                        Map<String,String> now=sampleDisplay(readProps());
                        if(!scope(now,"PQ").equals(scope(before,"PQ"))||!Objects.equals(now.get("state"),before.get("state"))||exiting!=customSaved())
                            throw new IOException("画质或游戏状态已变化，请重新确认");
                        if(exiting)leaveCustom(back);else enterCustom(now);
                        msgOut=exiting?"原自定义画质已恢复，MStar 设置未变":"游戏模式已开启，可调整运动补偿和 3D 降噪";
                    }catch(Exception|LinkageError e){error=true;msgOut=e instanceof IOException?e.getMessage():"接口未确认，请核对画质";}
                    String result=msgOut;boolean warn=error;
                    ui.post(()->{busy=false;if(!isDestroyed())refresh(result,warn);});
                });
            }).show();
    }
    void forcePreview(){
        if(customSaved()){modePicker();return;}
        if(!ready()||live==null)return;
        Map<String,String> before=live;
        boolean off=nativeOn(before);
        if(!off&&!preferNative(before)){note("请使用内置输入和原厂普通游戏选项",true);return;}
        String body="|极米 HDMI 游戏模式|"+(off?"开|→  关":"关|→  开")+"\n"+
            (off?"退出后可能恢复插帧和降噪，操作反馈可能变慢。MStar 解码保持原值。":matched&&ai(before)?"#本机 AI 画质预计变化\n"+effects(before,true):"原厂可能接管运动补偿和降噪。")+
            "\n内置应用也可请求原厂普通档。不会切换到 HDMI 输入或开启极速档。";
        new Panel().setTitle(off?"关闭 HDMI 游戏模式   /   极米":"极米 HDMI 游戏模式   /   普通档").setMessage(body)
            .setNegativeButton("取消",null).setPositiveButton(off?"关闭游戏":"强制开启",(d,n)->{
                if(!ready())return;
                beginChange(off?"关闭极米 HDMI 游戏模式":"开启极米 HDMI 游戏模式","检查输入源、画质和游戏选项");
                pool.execute(()->{
                    String result;boolean warn=false;
                    try{
                        Map<String,String> now=sampleDisplay(readProps());
                        if(!(off?nativeOn(now):preferNative(now))||!scope(before,"PQ").equals(scope(now,"PQ")))
                            throw new IOException("输入或画质已变化，请重新确认");
                        requestOrdinary(!off);
                        result=off?"已关闭极米 HDMI 游戏模式，解码配置未动":"已开启极米 HDMI 游戏模式，解码配置未动";
                    }catch(Exception|LinkageError e){
                        warn=true;result=e instanceof IOException?e.getMessage():"原厂接口未确认";
                    }
                    String msg=result;boolean err=warn;
                    ui.post(()->{busy=false;if(!isDestroyed())refresh(msg,err);});
                });
            }).show();
    }
    void requestOrdinary(boolean enable)throws Exception{
        boolean accepted=setInternalState(enable?0:1);
        SystemClock.sleep(1100);
        step("核对极米游戏状态",enable?"确认游戏模式开启，读取插帧和降噪档位":"确认游戏模式关闭，读取当前图像模式");
        Map<String,String> after=sampleDisplay(readProps());
        if(!accepted||!(enable?nativeOn(after):preferNative(after)))throw new IOException("原厂游戏状态未确认，请查看最新读数");
    }
    void gamePreview(){
        if(!ready()||live==null)return;
        SharedPreferences p=session();
        boolean off=p.getBoolean("active",false);
        Map<String,String> before=live;
        String game=before.get("VDEC");
        boolean on=nativeOn(before),decoder="1".equals(game);
        if(!off){
            if(!on&&!preferNative(before)){
                if(!matched){
                    new Panel().setTitle("无法联动画质").setMessage("未识别到兼容的内置输入和原厂游戏选项。可单独尝试 MStar 游戏模式，之后请在同一入口恢复。")
                        .setNegativeButton("返回",null).setPositiveButton("查看解码设置",(d,i)->quick(1)).show();
                }else note("需要内置输入和原厂普通游戏选项",true);
                return;
            }
            if(!valid(game)){note("解码属性不可用",true);return;}
            if(on&&decoder&&!dlpSupported(before)){linkage();return;}
        }
        StringBuilder msg=new StringBuilder();
        if(off){
            if(p.contains(DLP_BACKUP)){
                if(!dlpSupported(before)){note("请切回内置 4K60 或 1080p120 再恢复 DLP，原值已保留",true);return;}
                msg.append("|DLP 低延迟（实验）|恢复为").append(p.getInt(DLP_BACKUP,-1)==1?"开":"关").append("\n");
            }else msg.append("|DLP 低延迟（实验）|未参与本次联动，保持原值\n");
            if(p.contains("LowLatency")||p.contains("DisableTunnel"))msg.append("#本次恢复包含旧版联动修改的解码设置\n");
            if(customSaved())msg.append("|助手游戏模式|退出并恢复自定义画质\n");
            msg.append("|极米 HDMI 游戏模式|").append(p.getBoolean("native",false)?"关闭":customSaved()?"恢复开启":"保留当前设置").append("\n");
            for(int i:ORDER)if(p.contains(QUICK[i]))msg.append("|").append(SHORT[i]).append("|")
                .append(GOAL[i].equals(raw(before,QUICK[i]))?"恢复为 "+quickLabel(i,p.getString(QUICK[i],null)):"保留当前设置").append("\n");
            if(p.contains("profile"))msg.append("恢复旧版会话的自定义参数和图像模式。\n");
            msg.append("恢复后可能重新启用插帧或增加排队，操作反馈可能变慢。");
        }else{
            msg.append("|助手游戏模式|").append(customSaved()?"退出并恢复自定义画质":"保持关闭").append("\n");
            msg.append("|极米 HDMI 游戏模式|").append(on?"已开，保持":"关  →  开").append("\n")
               .append("|MStar 游戏模式|").append(decoder?"已开，保持":quickLabel(1,game)+"  →  开").append("\n");
            msg.append("|DLP 低延迟（实验）|").append(!matched?"设备未验证，跳过":dlpSupported(before)?"记录原值 → 开启":"当前时序不支持，跳过").append("\n");
            if(dlpSupported(before))msg.append("关闭时按芯片原值恢复。不改梯形、抗锯齿、XPR 或输出时序。\n!可能短暂黑屏。4K60 写入尚未实测。\n");
            if(matched&&!on&&ai(before))msg.append("#本机 AI 画质预计变化\n").append(effects(before,true));
            msg.append(decoderPlan(before)).append("两项独立设置保持原值。");
        }
        if(off?p.contains("VDEC"):!decoder)msg.append("\n!全局解码变更可能导致黑屏或断流，请重新连接串流。");
        new Panel().setTitle(off?"关闭与恢复":"开启串流游戏模式").setMessage(msg)
            .setNegativeButton("取消",null).setPositiveButton(off?"恢复":"开启",(a,b)->{
                if(ready())applyGame(before,off);
            }).show();
    }
    void writeOne(Map<String,String> now,String k,String to)throws Exception{
        if(!editable(now,k))throw new IOException("当前配置不可调整");
        int i=index(k);
        if(i>=0){
            if(!valid(to)||!get(i).equals(raw(now,k)))throw new IOException("属性已变化，请重试");
            step("设置"+settingLabel(k),display(k,raw(now,k))+" → "+display(k,to));
            set(i,to);return;
        }
        if(num(to)<0||num(to)>maxValue(k))throw new IOException("超出可调范围");
        Object tv=manager("GmTvManager");
        Map<String,String> check=new HashMap<>();
        readValue(check,tv,"CurrentInputSource",null);
        readValue(check,tv,"PictureMode",0);
        readValue(check,manager("DisplayManager"),"DlpLumensMode",null);
        readValue(check,tv,k,0);
        if(!editable(check,k)||!scope(check,k).equals(scope(now,k))||!raw(now,k).equals(raw(check,k)))
            throw new IOException("画质配置已变化，请重新确认");
        if(!Boolean.TRUE.equals(tv.getClass().getMethod("set"+k,int.class,int.class).invoke(tv,0,num(to))))
            throw new IOException("极米接口未确认写入，请核对读数");
        SystemClock.sleep(300);
        step("核对"+settingLabel(k),"读取极米当前档位，目标为 "+display(k,to));
        readValue(check,tv,k,0);
        if(!to.equals(raw(check,k)))throw new IOException("画质回读不一致");
    }
    void applyGame(Map<String,String> before,boolean off){
        int epoch=dlpEpoch;
        dlpSample=DLP_NONE;syncDlp(live);
        beginChange(off?"关闭串流游戏模式":"开启串流游戏模式",off?"对照开启前的记录和当前解码设置":"检查画质、原厂游戏和 MStar 游戏设置");
        pool.execute(()->{
            SharedPreferences p=session();
            String feedback;boolean warn=false;
            long readback=DLP_NONE;
            String readScope="";
            try{
                Map<String,String> now=sampleDisplay(readProps());
                if(off!=p.getBoolean("active",false))throw new IOException("联动记录已变化，请重新确认");
                boolean manageDlp=off?p.contains(DLP_BACKUP):dlpSupported(before);
                if((manageDlp&&!dlpSupported(now))||(!off&&timingId(before)!=timingId(now)))
                    throw new IOException("输入源或时序变化，请确认后再操作");
                for(int i:ORDER){
                    if(off?!p.contains(QUICK[i]):i!=1)continue;
                    String k=QUICK[i];
                    if(!Objects.equals(raw(now,k),raw(before,k))||!scope(now,k).equals(scope(before,k)))
                        throw new IOException("预览后配置发生变化，请重新确认");
                }
                if(!off){
                    if(!scope(before,"PQ").equals(scope(now,"PQ")))throw new IOException("画质已变化");
                    if(!(preferNative(now)||nativeOn(now))||!Objects.equals(now.get("state"),before.get("state"))||!editable(now,"VDEC"))
                        throw new IOException("原厂游戏或解码状态变化");
                    int original=-1;
                    if(manageDlp){
                        step("读取 DLP 低延迟（实验）","保存切换画质前的硬件状态，读取失败将停止");
                        original=dlpState(captureDlp());
                        if(epoch!=dlpEpoch||!active)throw new IOException("已离开确认界面");
                        if(customSaved()&&!p.edit().putBoolean("active",true).putInt(DLP_BACKUP,original)
                                .putBoolean("native",!custom().getBoolean("prior",false)).commit())
                            throw new IOException("无法保存 DLP 原值，停止联动");
                    }
                    if(customSaved()){
                        leaveCustom(custom().getBoolean("prior",false));
                        now=sampleDisplay(readProps());
                        if(!Objects.equals(now.get("VDEC"),before.get("VDEC"))||!(preferNative(now)||nativeOn(now)))throw new IOException("画质恢复后游戏设置已变化");
                    }
                    step("保存开启前的设置","记录原厂游戏状态和画质读数");
                    SharedPreferences.Editor save=p.edit().clear().putBoolean("active",true).putBoolean("native",!nativeOn(now));
                    if(manageDlp)save.putInt(DLP_BACKUP,original);
                    for(String key:EFFECT_KEYS)save.putString("before."+key,now.get(key));
                    if(!save.commit())throw new IOException("无法保存开启前读数");
                    if(!nativeOn(now))requestOrdinary(true);
                    else step("保留极米 HDMI 游戏模式","原厂游戏已开启，不重复设置");
                }
                if(off&&customSaved())leaveCustom(!p.getBoolean("native",false));
                for(int j=0;j<ORDER.length;j++){
                    int i=ORDER[off?ORDER.length-1-j:j];
                    if(!off&&i!=1)continue;
                    String k=QUICK[i],v=raw(now,k),id=scope(now,k);
                    if(!editable(now,k))continue;
                    if(off){
                        if(!p.contains(k)||!id.equals(p.getString(k+".scope","")))continue;
                        if(GOAL[i].equals(v)){step("恢复"+settingLabel(k),"读取开启前的设置");writeOne(now,k,p.getString(k,null));}
                        p.edit().remove(k).remove(k+".scope").commit();
                    }else if(!meets(i,v)){
                        if(!p.edit().putBoolean("active",true).putString(k,v).putString(k+".scope",id).commit())
                            throw new IOException("无法保存原值，停止写入");
                        writeOne(now,k,GOAL[i]);
                    }
                }
                if(off&&p.getBoolean("native",false))exitNative(p);
                if(off)restorePreset(p);
                step("核对串流设置","读取当前画质、游戏解码和显示时序");
                Map<String,String> after=sampleDisplay(readProps());
                if(!off&&(!nativeOn(after)||!"1".equals(after.get("VDEC"))))throw new IOException("画质或解码联动未确认");
                if(manageDlp){
                    if(!dlpSupported(after)||timingId(after)!=timingId(before))
                        throw new IOException("输出时序变化，已停止 DLP 操作");
                    int target=off?p.getInt(DLP_BACKUP,-1):1;
                    step(off?"恢复 DLP 低延迟（实验）":"核对 DLP 低延迟（实验）","读取芯片，已为目标状态时不重复写入");
                    readback=setSessionDlp(target,epoch);
                    readScope=dlpContext(after);
                }
                boolean pending=false;
                for(int i:ORDER)pending|=p.contains(QUICK[i]);
                if(off&&pending){feedback="部分项目待恢复，请切回开启时的信号源、画质和亮度档后再关闭";warn=true;}
                else{
                    if(off&&!p.edit().clear().commit())throw new IOException("恢复完成，但联动记录清理失败");
                    feedback=off?"已恢复本次联动"+(manageDlp?"，DLP 已恢复为"+dlpLabel(readback):""):
                        manageDlp?"画质、MStar 和 DLP 低延迟已核对，梯形设置未调整":"已联动画质和 MStar，当前时序未联动 DLP";
                }
            }catch(Exception|LinkageError e){
                feedback=(e instanceof IOException?e.getMessage():"接口未确认")+(p.getBoolean("active",false)?"。已保留记录，可用主按钮恢复":"。已停止联动");warn=true;
            }
            String result=feedback;boolean error=warn;
            long hardware=readback;String context=readScope;
            ui.post(()->{
                if(epoch==dlpEpoch&&validDlp(hardware))showDlpSnapshot(hardware,context);
                busy=false;if(!isDestroyed())refresh(result,error);
            });
        });
    }
    void build(){
        controls.clear();;
        FrameLayout frame=new FrameLayout(this);frame.setBackgroundColor(BG);
        LinearLayout root=layout(null,false,0,0);
        frame.addView(root,new FrameLayout.LayoutParams(px(871),px(482),Gravity.CENTER));
        LinearLayout header=layout(root,true,870,59);
        ImageView icon=new ImageView(this);icon.setImageResource(getApplicationInfo().icon);
        header.addView(icon,px(45),px(45));gap(header,12);
        String title=page==5?"H6    /    全部设置":"H6  串流助手";
        text(header,title,24,WHITE,223,46).setTypeface(Typeface.DEFAULT_BOLD);
        driverSummary=text(header,"",15,GREEN,322,46);driverSummary.setGravity(Gravity.CENTER);
        text(header,(!loaded?"正在读取":matched?"G0054":experimental?"未验证   ·   兼容试用":"设备未核实   ·   仅查看")+"       7.8",15,experimental?GOLD:DIM,265,46).setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        menu=layout(root,false,871,351);
        if(page==0){
            dashboard();
        }else studio();
        hint=text(root,"",16,GREEN,870,37);
        status=text(root,"",15,DIM,870,32);
        note(lastMessage.isEmpty()?(page==5?NOTES[tab]:page==0?"方向键移动     菜单键重新读取     返回键退出":"方向键移动     返回键回到首页"):lastMessage,warning);
        int wanted=focusId;
        setContentView(frame);
        View target=controls.get(wanted);
        if(target==null&&page==5)target=controls.get(100+tab);
        if(target==null)target=controls.values().iterator().next();
        target.requestFocus();
    }
    Map<String,String> live;
    static Object manager(String name)throws Exception{
        return Class.forName("com.xgimi.gmpf.api."+name).getMethod("getInstance").invoke(null);
    }
    static void readValue(Map<String,String> m,Object obj,String key,Integer src){
        try {
            Object v=src==null?obj.getClass().getMethod("get"+key).invoke(obj):
                obj.getClass().getMethod("get"+key,int.class).invoke(obj,src);
            if(v instanceof Number)m.put(key,v.toString());
        }catch(Exception|LinkageError ignored){}
    }
    Map<String,String> sampleDisplay(String[] props){
        return sampleDisplay(props,matched);
    }
    Map<String,String> sampleDisplay(String[] props,boolean verified){
        Map<String,String> m=new HashMap<>();
        if(verified)m.put("Hardware","verified");
        m.put("LowLatency",props[0]);
        m.put("VDEC",props[1]);
        for(int i=2;i<PROP.length;i++)if(!"AA".equals(PROP[i]))try{m.put(PROP[i],get(i));}catch(Exception ignored){}
        if(props[2]!=null)m.put("AA",props[2]);
        try{
            Object tv=manager("GmTvManager");
            readValue(m,tv,"CurrentInputSource",null);
            int src=Integer.parseInt(m.get("CurrentInputSource"));
            if(src>=0)for(String k:new String[]{"PictureMode","MemcLevel","3DNR","UcdLevel","Sharpness","Saturation","Brightness","Contrast","ColorTemperature","TvGammaLevel","GameModeOptionForSource"})
                readValue(m,tv,k,src);
        }catch(Exception|LinkageError ignored){}
        try{
            Object d=manager("DisplayManager");
            for(String k:new String[]{"GameModeOption","CurrentKeystoneMode","CorrectKeystone","DlpLumensMode","ScreenZoomfactor"})
                readValue(m,d,k,null);
            Class<?> type=Class.forName("com.xgimi.gmpf.rp.GameModeProp");
            Object game=type.getConstructor().newInstance();
            if(Boolean.TRUE.equals(d.getClass().getMethod("getGameModeProp",type).invoke(d,game)))
                for(String f:new String[]{"state","type","gameModeOpt"})m.put(f,String.valueOf(type.getField(f).get(game)));
            Class<?> coord=Class.forName("com.xgimi.gmpf.rp.KeyStoneCoordinates");
            Object corners=coord.getConstructor().newInstance();
            d.getClass().getMethod("getCorrectKeystone",coord).invoke(d,corners);
            for(String f:new String[]{"leftTop","rightTop","leftBottom","rightBottom"})
                m.put(f,coord.getField(f+"X").get(corners)+"/"+coord.getField(f+"Y").get(corners));
        }catch(Exception|LinkageError ignored){}
        String[] sys={"vendor.mstar.osd.enableTrapezoid","vendor.mstar.osd.manualkeystone","vendor.mstar.trapezoid.enable"};
        String[] tags={"osd","manual","trap"};
        for(int i=0;i<sys.length;i++)try{
            String v=exec("/system/bin/getprop",sys[i]);
            if(!v.isEmpty())m.put(tags[i],v);
        }catch(Exception ignored){}
        details(m);
        return m;
    }
    @Override public boolean dispatchKeyEvent(KeyEvent e){
        int key=e.getKeyCode();
        if(page==0&&focusId==10&&key==22&&e.getAction()==0&&controls.get(17)!=null)return controls.get(17).requestFocus();
        if(page==5&&menu!=null&&e.getAction()==0){
            if(focusId==110&&key==19){tab=5;focusId=105;lastMessage="";build();return true;}
            if(focusId>=100&&focusId<106){
                int n=focusId-100;
                if(key==22){enterTab(n);return true;}
                if((key==19&&n>0)||(key==20&&n<5)){
                    tab=n+(key==19?-1:1);focusId=100+tab;lastMessage="";build();return true;
                }
            }else if(focusId>=200&&key==21){focusId=100+tab;build();return true;}
        }
        if(menu!=null&&key==KeyEvent.KEYCODE_MENU){
            if(e.getAction()==0&&e.getRepeatCount()==0)refresh();
            return true;
        }
        return super.dispatchKeyEvent(e);
    }
    @Override public void onBackPressed(){
        if(page==5&&focusId>=200){focusId=100+tab;build();}else if(page!=0)go(0);else super.onBackPressed();
    }
    void coldRestart(){
        if(!active||!matched||busy||progress!=null||outputTrial!=null||pqVideo!=null){
            note("请等待设备核对和当前操作完成，再打开电源菜单",true);return;
        }
        try{
            Intent i=new Intent("com.xgimi.action.shutdown");
            i.setClassName("com.xgimi.shutdown","com.xgimi.systemui.service.SystemUIService");
            if(startService(i)==null)throw new IllegalStateException();
            note("请在极米电源菜单选择「重启」，返回键取消",false);
        }catch(RuntimeException e){
            infoDialog("无法打开电源菜单","请按遥控器电源键，选择「重启」。",false);
        }
    }
    void launch(){
        android.content.pm.PackageManager pm=getPackageManager();
        Intent i=pm.getLeanbackLaunchIntentForPackage("com.limelight");
        if(i==null)i=pm.getLaunchIntentForPackage("com.limelight");
        try{if(i==null)throw new ActivityNotFoundException();startActivity(i);}
        catch(RuntimeException ex){note("没有可启动的 Moonlight（com.limelight）",true);}
    }
    private static String exec(String... args)throws Exception{
        java.lang.Process p=new ProcessBuilder(args).redirectErrorStream(true).start();
        try{
            if(!p.waitFor(2,TimeUnit.SECONDS))throw new IOException("操作超时");
            BufferedReader r=new BufferedReader(new InputStreamReader(p.getInputStream()));
            String line=r.readLine();r.close();
            if(p.exitValue()!=0)throw new IOException("系统拒绝访问");
            return line==null?"":line.trim();
        }finally{p.destroy();}
    }
    private static boolean valid(String v){return "".equals(v)||"1".equals(v)||"0".equals(v);}
    private String get(int i)throws Exception{
        return exec("/system/bin/getprop",KEYS[i]);
    }
    private void set(int i,String value)throws Exception{
        exec("/system/bin/setprop",KEYS[i],value);
        step("核对"+settingLabel(PROP[i]),"重新读取配置，目标为"+display(PROP[i],value));
        if(!value.equals(get(i)))throw new IOException("写入后回读不匹配");
    }

    boolean ready(){
        if(busy){note("检测中，请稍候",true);return false;}
        if(!canAdjust()||!valid(current[0])||!valid(current[1])){note("未授权试用或解码属性异常，仅供查看",true);return false;}
        return true;
    }
    void refresh(){refresh(page==5?"":"方向键移动     菜单键重新读取     返回键"+(page==0?"退出":"回到首页"),false);}
    void refresh(String msg,boolean warn){
        if(busy)return;busy=true;
        ChangeProgress task=progress;
        boolean trial=experimental;
        int epoch=dlpEpoch;
        if(task!=null)task.step(warn?"操作未确认，正在重新读取":"更新画质和解码读数","同步首页及详细设置中的当前值");
        pool.execute(()->{
            String[] v=new String[3];
            boolean ok=false;
            try{
                ok=FW.equals(Build.FINGERPRINT)&&"Product_gaiyaSE".equals(Build.PRODUCT)&&"G0054".equals(exec("/system/bin/getprop","ro.xgimi.modelname"));
                v[0]=get(0);v[1]=get(1);
                v[2]=exec("/system/bin/getprop","vendor.trapezoid.xgimi.aa");
            }catch(Exception ignored){}
            boolean readable=valid(v[0])&&valid(v[1]);
            boolean match=ok&&readable;
            Map<String,String> sample=readable&&accessAllowed(match,trial)?sampleDisplay(v,match):null;
            long initial=task==null&&match&&active&&epoch==dlpEpoch&&dlpSupported(sample)?captureDlp():DLP_NONE;
            ui.post(()->{
                if(active&&epoch==dlpEpoch&&initial!=DLP_NONE)showDlpSnapshot(initial,dlpContext(sample));
                acceptSample(sample,v);busy=false;matched=match;

                loaded=true;
                if(isDestroyed())return;
                String feedback=sample!=null||warn?msg:"机型、固件或属性不匹配，已禁止写入";
                note(feedback,warn||!match);
                build();
                if(task!=null&&task==progress)task.finish(feedback,warn||!match);
                else offerCompatibility();
            });
        });
    }
    String[] readProps()throws Exception{
        return new String[]{get(0),get(1),exec("/system/bin/getprop","vendor.trapezoid.xgimi.aa")};
    }
    void acceptSample(Map<String,String> data,String[] p){
        syncDlp(data);
        live=data;
        sampledAt=System.currentTimeMillis();
        System.arraycopy(p,0,current,0,2);
    }
    boolean dashboardRunning;
    final Runnable monitor=new Runnable(){
        public void run(){
            if(!active||isDestroyed())return;
            ui.postDelayed(this,2000);
            if((page!=0&&page!=5)||busy||!canAdjust()||dashboardRunning)return;
            dashboardRunning=true;
            pool.execute(()->{
                String[] props=new String[3];
                Map<String,String> result=null;
                try{
                    props=readProps();
                    if(valid(props[0])&&valid(props[1]))result=sampleDisplay(props);
                }catch(Exception ignored){}
                String[] p=props;Map<String,String> data=result;
                ui.post(()->{
                    dashboardRunning=false;
                    if(active&&(page==0||page==5)&&!busy&&!isDestroyed()){
                        boolean changed=!Objects.equals(raw(live,"PictureMode"),raw(data,"PictureMode"));
                        acceptSample(data,p);
                        if(changed){lastMessage="";warning=false;build();}
                        else if(page==5)paintStudio();else paintReadings();
                    }
                });
            });
        }
    };
    static final String[] TABS={"画质调节","技术详情","游戏解码","视频渲染","梯形校正","DLP 输出"};
    static final String[][] FIELDS={
        {"MemcLevel","Bypass","3DNR","UcdLevel","Sharpness","Saturation","Brightness","Contrast","ColorTemperature","TvGammaLevel"},
        {"PictureMode","CurrentInputSource","Param12","Param9","NoiseIds","ColorIds","CurveIds","Video","DlpRead","DlpWrite"},
        {"PQGame","AA","GameModeOption","GameModeOptionForSource","GameState","VDEC","LowLatency","DisableTunnel","DlpDelay","Video"},
        {"Talk","MF","Detile","Planar","Specific","Video","VideoType"},
        {"CurrentKeystoneMode","CorrectKeystone","ScreenZoomfactor","Top","Bottom","AA","osd","Manual"},
        {"DisplayBranch","DlpDelay","Output","DlpXPRMode","PanelShift","currentTimingIdx","capabilityIdx","Android","DlpImageVersion","DlpLumensMode"}
    };
    static final String[][] LABELS={
        {"运动补偿","高级 · 旁路","3D 降噪","UCD","锐度","饱和度","亮度","对比度","色温","Gamma"},
        {"画质模式","输入源","插帧 · 参数 12","PQ 游戏 · 参数 9","降噪编号","画面编号","色彩编号","视频信息","DLP 低延迟读取","DLP 低延迟写入"},
        {"PQ 游戏标志","梯形抗锯齿 AA","原厂游戏选项","信号源游戏项","状态 / 类型 / 参数","MStar 游戏模式","独立低延迟解码","内部通道限制","DLP 低延迟","视频信息"},
        {"视频通话策略","禁用 MFCodec","软件去平铺","平面渲染","指定解码器","视频信息","类型 / HDMI 标志"},
        {"校正模式","校正原始值","画面缩放","左上 / 右上","左下 / 右下","梯形抗锯齿","OSD 梯形","手动 / 梯形使能"},
        {"机型配置","KST / DLP 游戏","输出时序","XPR 配置","面板时钟偏移","当前时序编号","能力编号","Android 显示","DLP 固件","亮度档位"}
    };
    static final String[] NOTES={
        "旁路和运动补偿共用档位。AI 画质下仅显示原厂读数。",
        "参数 9 和 12 来自 HD0 驱动查询，按确定查看窗口句柄和预设对照。",
        "解码属性全局生效，重连后验证。原厂极速可能重置梯形，本页只查看其状态。",
        "全局实验项，可能影响其他播放器。MFCodec 与运动补偿是不同功能。",
        "可单独调整梯形抗锯齿。四角坐标只读，切换画质可能覆盖抗锯齿设置。",
        "输出时序和系统显示可能不同。这里无法测量画面实际延迟。"
    };
    static final String[] PROP={"LowLatency","VDEC","DisableTunnel","Talk","MF","Detile","Planar","Specific","AA"};
    static final String[] LEVEL={"关","低","中","高","旁路"};
    int tab;
    final TextView[] badges=new TextView[TABS.length], cells=new TextView[10], marks=new TextView[10];
    TextView stamp;
    SharedPreferences history(){return settings("adjustments");}
    static int index(String k){return Arrays.asList(PROP).indexOf(k);}
    static boolean picture(String k){return Arrays.asList(FIELDS[0]).contains(k);}
    // G0054: the factory AI picture profile reports 10 on the verified firmware.
    static boolean ai(Map<String,String> data){return "10".equals(raw(data,"PictureMode"));}
    static boolean locked(Map<String,String> data){return nativeOn(data)||ai(data)||num(raw(data,"PictureMode"))<0;}
    void enterTab(int n){
        tab=n;focusId=locked(live)&&n==0?100:200;
        lastMessage="";warning=false;build();
    }
    static String real(String k){return k.equals("Bypass")?"MemcLevel":k;}
    static String raw(Map<String,String> m,String k){return m==null?null:m.get(real(k));}
    static int num(String s){try{return Integer.parseInt(s);}catch(Exception e){return -999;}}
    static String scope(Map<String,String> m,String k){
        return index(k)>=0?k:k+"."+raw(m,"CurrentInputSource")+"."+raw(m,"PictureMode")+"."+raw(m,"DlpLumensMode");
    }
    static String display(String k,String v){
        if(v==null)return "—";
        if(k.equals("PictureMode")&&"10".equals(v))return "AI 画质  ·  10";
        int i=num(v);
        if(k.equals("DisableTunnel"))return v.isEmpty()?"跟随系统":i==1?"禁止":i==0?"允许尝试":v;
        if(k.equals("AA"))return "1".equals(v)?"开  ·  1":"0".equals(v)?"关  ·  0":v.isEmpty()?"未设置":"未知";
        if(k.equals("VDEC")||k.equals("LowLatency"))return v.isEmpty()?"跟随系统":i==1?"开启":i==0?"关闭":v;
        if(index(k)>=0)return v.isEmpty()?"未设置":i==1?"是  ·  1":i==0?"否  ·  0":v;
        if(k.equals("MemcLevel")&&i>=0&&i<5)return LEVEL[i]+"  ·  "+v;
        if(k.equals("Bypass"))return i==4?"已旁路":i>=0&&i<=3?"未旁路":"未知";
        if(k.equals("3DNR")&&i>=0&&i<5)return (i==4?"自动":LEVEL[i])+"  ·  "+v;
        if(k.equals("GameModeOption")&&(i==1||i==2))return (i==1?"普通":"极速")+"  ·  "+v;
        if(k.equals("DlpXPRMode"))return v.equals("true")?"开 · 配置值":v.equals("false")?"关 · 配置值":"未知";
        if(k.equals("CurrentInputSource")&&i>=0&&i<=3)return (i==0?"内置":"HDMI "+i)+"  ·  "+v;
        return v;
    }
    static String pair(Map<String,String> m,String a,String b,String sep){
        return m.containsKey(a)&&m.containsKey(b)?m.get(a)+sep+m.get(b):"—";
    }
    static void info(Map<String,String> m,Object o,String type,String fields){
        try{
            Class<?> t=Class.forName("com.xgimi.gmpf.rp."+type);
            Object data=t.getConstructor().newInstance();
            if(Boolean.TRUE.equals(o.getClass().getMethod("get"+type,t).invoke(o,data))){
                for(String k:fields.split(" "))try{m.put(k,String.valueOf(t.getField(k).get(data)));}catch(Exception ignored){}
            }else m.put(type+"Error","接口未返回有效数据");
        }catch(Exception|LinkageError ignored){m.put(type+"Error","接口暂不可用");}
    }
    void details(Map<String,String> m){
        try{
            Object d=manager("DisplayManager");
            info(m,d,"OutputTimingInfo","currentHorizontalRes currentVerticalRes currentTimingIdx capabilityIdx verticalFreq displayWidth displayHeight");
            for(String k:new String[]{"DlpXPRMode","DlpImageVersion"})try{
                Object v=d.getClass().getMethod("get"+k).invoke(d);
                if(v!=null)m.put(k,v.toString());
            }catch(Exception|LinkageError ignored){}
            info(m,manager("GmTvManager"),"VideoInfo","width height frameRate videoType bHdmiOrDvi");
        }catch(Exception|LinkageError ignored){}
        m.put("Output",pair(m,"currentHorizontalRes","currentVerticalRes"," × ")+(m.containsKey("verticalFreq")?"   "+m.get("verticalFreq")+" Hz":""));
        boolean verified=hardwareVerified(m);
        m.put("DisplayBranch",verified?"TI 6540 · DLP 联合校正":"未验证");
        m.put("PanelShift",verified?"本机游戏分支不使用":"未验证");
        m.put("Size",pair(m,"displayWidth","displayHeight"," × "));
        m.put("Video",m.getOrDefault("VideoInfoError",pair(m,"width","height"," × ")+"   /   "+m.getOrDefault("frameRate","—")));
        m.put("VideoType",pair(m,"videoType","bHdmiOrDvi","   /   "));
        if(verified)sampleHd0(m);
        else m.put("HD0","未验证，跳过");
        m.put("GameState",gameStateLabel(m)+"   /   "+pair(m,"type","gameModeOpt","   /   "));
        m.put("Top",pair(m,"leftTop","rightTop","      "));
        m.put("Bottom",pair(m,"leftBottom","rightBottom","      "));
        m.put("Manual",pair(m,"manual","trap","    /    "));
        int level=num(m.get("MemcLevel"));

        if(verified){
            m.put("NoiseIds","降噪 13、14、30   /   UCD 未确认");
            m.put("ColorIds","锐度 16   /   亮度 18   /   对比度 21");
            m.put("CurveIds","饱和度 20   /   色温 2   /   Gamma 28");
        }

        Display.Mode dm=getWindowManager().getDefaultDisplay().getMode();
        m.put("Android",String.format(Locale.ROOT,"%d × %d    %.2f Hz",dm.getPhysicalWidth(),dm.getPhysicalHeight(),dm.getRefreshRate()));
    }
    void studio(){
        LinearLayout body=layout(menu,true,871,351);
        LinearLayout rail=layout(body,false,211,351);
        for(int i=0;i<TABS.length;i++){
            final int n=i;
            LinearLayout tile=layout(rail,true,210,46);
            text(tile,"   "+TABS[i],17,i==tab?GREEN:WHITE,114,46).setTypeface(Typeface.DEFAULT_BOLD);
            badges[i]=text(tile,"",14,DIM,92,46);
            bind(tile,100+i,i==0&&locked(live)?(nativeOn(live)?"请先退出原厂游戏模式":ai(live)?"请先在极米设置的「亮度与显示 → 图像模式」切换到非 AI 画质":"画质模式未读到，请按菜单键重读"):"进入"+TABS[i]+"    /    右键查看参数",()->enterTab(n));
            if(i==tab)tile.setBackground(shape(0xff19423f,11));
            gap(rail,5);
        }
        LinearLayout back=layout(rail,true,210,42);
        text(back,"   ‹   返回首页",16,DIM,208,42);
        bind(back,110,"返回首页",()->go(0));
        gap(body,19);
        LinearLayout right=layout(body,false,640,351);
        stamp=text(right,"",14,DIM,638,28);
        int h=FIELDS[tab].length>8?29:37;
        for(int i=0;i<FIELDS[tab].length;i++){
            final int n=i;
            String k=FIELDS[tab][i];
            LinearLayout row=layout(right,true,640,h);
            text(row,"   "+LABELS[tab][i],16,WHITE,185,h);
            cells[i]=text(row,"",16,GREEN,306,h);
            cells[i].setSingleLine(true);cells[i].setAutoSizeTextTypeUniformWithConfiguration(px(10),px(16),1,0);
            marks[i]=text(row,"",14,DIM,136,h);
            marks[i].setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
            if(picture(real(k))&&locked(live)){
                ((TextView)row.getChildAt(0)).setTextColor(DIM);
                row.setEnabled(false);
                row.setBackground(shape(0xff172430,13));
            }else bind(row,200+i,index(k)>=0?KEYS[index(k)]:picture(real(k))?"调整"+LABELS[tab][i]+"    /    写入前预览":"查看读数说明",()->edit(n));
            gap(right,3);
        }
        paintStudio();
    }
    // A stored target is a record of a confirmed edit, never a command to reapply it.
    int state(String k){
        String id=scope(live,k), wanted=records(k).getString(id+".target",null);
        if(wanted==null)return 0;
        String actual=raw(live,k);
        if(actual==null)return 3;
        if(!wanted.equals(actual))return 4;
        return records(k).getBoolean(id+".advanced",false)?2:1;
    }
    static final int[] COLORS={DIM,GREEN,GOLD,0xff90bfff,0xffff9186};
    static final String[] STATES={"","已调整","已微调","待核对","有冲突"};
    void paintStudio(){
        paintHd0();
        for(int t=0;t<TABS.length;t++){
            int highest=0;
            for(int i=0;i<FIELDS[t].length;i++){
                String k=FIELDS[t][i], key=real(k);
                int st=state(key);highest=Math.max(st,highest);
                if(t!=tab)continue;
                String shown=display(k,raw(live,k));
                cells[i].setText(shown);
                if(picture(key)&&locked(live)){
                    cells[i].setTextColor(DIM);
                    marks[i].setText(nativeOn(live)?"原厂游戏 · 只读":ai(live)?"AI 画质 · 只读":"暂不可调");
                    marks[i].setTextColor(DIM);
                    continue;
                }
                if(!matched&&Arrays.asList("PQGame","Param9","Param12","DlpRead","DlpWrite","DlpDelay","Output","DlpXPRMode").contains(k)){
                    marks[i].setText("未适配 · 只读");marks[i].setTextColor(DIM);continue;
                }
                if("PQGame".equals(k)){marks[i].setText("驱动 / 预设   ›");marks[i].setTextColor(GOLD);continue;}
                if(k.equals("DlpWrite")){marks[i].setText("硬件诊断   ›");marks[i].setTextColor(GOLD);continue;}
                if(k.equals("DlpDelay")||k.equals("DlpRead")||k.equals("Output")||k.equals("DlpXPRMode")){
                    boolean trial=matched&&canPreview(live,k);
                    marks[i].setText(k.equals("DlpDelay")||k.equals("DlpRead")?"手动读取   ›":trial?"手动试用   ›":"查看条件   ›");
                    marks[i].setTextColor(trial?GOLD:DIM);continue;
                }
                boolean write=index(k)>=0||picture(key);
                marks[i].setText((st>0?STATES[st]:write?"调整":"只读")+(write?"   ›":""));
                marks[i].setTextColor(COLORS[st]);
            }
            badges[t].setText(highest==0?(t==tab?"查看中":""):STATES[highest]);
            badges[t].setTextColor(COLORS[highest]);
            if(t==0&&locked(live)){badges[t].setText("只读");badges[t].setTextColor(DIM);}
        }
        stamp.setText((tab==1?"固件分析    /    显示控制编号     ":"原厂与组件     /     ")+new java.text.SimpleDateFormat("HH:mm:ss",Locale.ROOT).format(new Date(sampledAt))+"    配置每 2 秒刷新   ·   DLP 显示采样时间");
    }
    static int maxValue(String k){
        switch(k){
            case "MemcLevel":case "3DNR":return 4;
            case "ColorTemperature":case "UcdLevel":return 3;
            case "TvGammaLevel":return 8;
            default:return 100;
        }
    }
    boolean editable(Map<String,String> data,String k){
        String v=raw(data,k);
        if(k.equals("AA"))return "0".equals(v)||"1".equals(v);
        if(index(k)>=0)return valid(v);
        return picture(k)&&!locked(data)&&"0".equals(raw(data,"CurrentInputSource"))
            &&num(raw(data,"DlpLumensMode"))>=0&&num(v)>=0&&num(v)<=maxValue(k);
    }
    void edit(int n){edit(tab,n);}
    void edit(int tab,int n){
        String field=FIELDS[tab][n],k=real(field),title=LABELS[tab][n],v=raw(live,k);
        if(index(k)<0&&!picture(k)){
            String desc=NOTES[tab];
            if(field.equals("DlpRead")||field.equals("DlpWrite")){dlpInfo();return;}
            if(field.equals("Param12")||field.equals("Param9")){displayFlags();return;}
            if(field.equals("Video"))desc="原厂接口返回宽、高和帧率原值，可能为空或为 0，不能据此判断 Moonlight 的实际帧率。";
            if(k.equals("DlpDelay")){dlpInfo();return;}
            if(k.equals("Output")||k.equals("DlpXPRMode")){previewOutput(k);return;}
            if(!matched&&Arrays.asList("DisplayBranch","PanelShift","currentTimingIdx","capabilityIdx").contains(k)){
                note("当前设备未验证，无法按 H6 的硬件编号解释",true);return;
            }
            if(k.equals("DisplayBranch")||k.equals("PanelShift")){
                infoDialog("G0054   /   固件配置","DLP 类型 11 对应 TI 6540，低延迟支持位为 1。梯形校正类型 6 通过 DLP 处理游戏请求。支持位不能说明当前已开启。\n\nPanel DCLK Shift 调整面板时钟。游戏代码仅在类型 3 的 C788 分支调用它，本机无须设置。",false);return;
            }
            if(k.equals("currentTimingIdx")||k.equals("capabilityIdx")){
                infoDialog(title+"   /   "+display(field,v),"编号 6 对应 4K 60 Hz，4 对应 1080p 120 Hz，7 对应 1080p 240 Hz（待实测）。本机 DLP 切换只处理这三档。能力编号不是可选档位列表。\n\n当前时序由极米显示服务回报，不能据此判断像素位移、串流帧率或端到端延迟。",false);return;
            }
            if(k.equals("PQGame")){displayFlags();return;}
            if(k.equals("GameState")){linkage();return;}
            infoDialog(title+"   /   "+display(field,v),desc,k.equals("GameModeOption"));return;
        }
        if(!ready())return;
        if(!editable(live,k)){note("AA".equals(k)?"未读到有效抗锯齿属性，暂不写入":"未读到有效配置，或当前不是内置信号源。仅供查看。",true);return;}
        Map<String,String> before=live;
        String id=scope(before,k), base=records(k).getString(id+".base",null);
        ArrayList<String> labels=new ArrayList<>(), values=new ArrayList<>();
        if(base!=null){
            labels.add("恢复修改前   ·   "+display(k,base));values.add(base);
            labels.add("保留当前值，清除本项记录");values.add(null);
        }
        ArrayList<String> options=new ArrayList<>();
        boolean advanced=index(k)>=0||field.equals("Bypass");
        if("AA".equals(k))Collections.addAll(options,"0","1");
        else if(index(k)>=0)Collections.addAll(options,VALUES);
        else if(field.equals("Bypass"))options.add("4");
        else if(maxValue(k)==100){
            for(int d:new int[]{-10,-5,-1,1,5,10}){
                int a=num(v)+d;if(a>=0&&a<=100)options.add(""+a);
            }
        }else for(int j=0;j<=(k.equals("MemcLevel")?3:maxValue(k));j++)options.add(""+j);
        for(String a:options)if(!a.equals(v)){
            labels.add(optionText(k,a));values.add(a);
        }
        if(labels.isEmpty()){note("当前已旁路。请选择原厂运动补偿档位退出旁路。",true);return;}
        String suffix=base==null?"":"    记录目标 "+display(k,records(k).getString(id+".target",null));
        String intro=k.equals("AA")?"只改抗锯齿属性，不改四角坐标。原厂切换画质时可能覆盖此值。":k.equals("VDEC")?decoderPlan(before):k.equals("LowLatency")?
            ("1".equals(raw(before,"VDEC"))?"MStar 游戏模式已开。即使关闭独立请求，游戏路径仍会要求尽早交帧。":"打开后请求解码器尽早交帧，减少排队等待。"):
            k.equals("DisableTunnel")?"MStar 游戏模式仅在未禁止时尝试直接送帧。允许尝试不等于通道已建立。":"";
        new Panel().setTitle(title+"   /   "+display(k,v)+suffix).setMessage(intro)
            .setItems(labels.toArray(new String[0]),(d,j)->confirmChange(before,k,title,values.get(j),advanced,base!=null&&j==0))
            .setNegativeButton("取消",null).show();
    }
    void confirmChange(Map<String,String> before,String k,String title,String to,boolean advanced,boolean restoring){
        String v=raw(before,k),id=scope(before,k);
        String msg=to==null?"只清除助手的记录，保留系统当前值。":
            "|当前   "+display(k,v)+"|改为   "+display(k,to)+"\n"+impact(k,to,before);
        if(to!=null&&"AA".equals(k))msg+="\n!切换图像模式时，极米可能覆盖设置。\n"+KEYS[index(k)];
        else if(to!=null&&index(k)>=0){
            if(index(k)>2&&propertyHelp(k)!=null)msg+="\n"+propertyHelp(k);
            msg+="\n!全局设置可能导致黑屏或断流，重连串流后验证。\n"+KEYS[index(k)];
        }
        if(state(k)==4&&to!=null)msg+="\n已有外部变化，继续将覆盖当前值。";
        if(restoring)msg+="\n仅恢复本项首次修改前的值，不恢复整套预设。";
        Panel dialog=new Panel().setTitle(title+"   /   变更预览").setMessage(msg)
            .setNegativeButton("取消",null).setPositiveButton(to==null?"清除记录":"确认应用",(d,j)->{
                if(!ready())return;
                if(to==null){forget(k,id);build();return;}
                commitChange(before,k,title,to,advanced);
            }).show();
        dialog.getButton(-2).requestFocus();
    }
    static String propertyHelp(String k){
        switch(k){
            case "VDEC":return "游戏解码曾导致视频服务重启。开启时还会请求低延迟，并尝试内部通道。";
            case "LowLatency":return "设为 0 仍可能由游戏路径或播放器请求低延迟。";
            case "DisableTunnel":return "1 禁止内部通道，0 仅允许尝试，不能保证启用。";
            case "Talk":return "影响解码器初始化，与直接调用 SetVideoTalk 不等价。";
            case "MF":return "这不是运动补偿开关。";
            case "Planar":case "Detile":case "Specific":return "可能改变视频路径，尚未确认对 Moonlight 的效果。";
            default:return null;
        }
    }
    void forget(String k,String id){
        records(k).edit().remove(id+".base").remove(id+".target").remove(id+".advanced").apply();
    }
    void commitChange(Map<String,String> before,String k,String title,String to,boolean advanced){
        beginChange("调整"+title,"核对当前值和目标值   ·   "+display(k,raw(before,k))+" → "+display(k,to));
        final int i=index(k);
        pool.execute(()->{
            String msg;boolean error=true;
            try{
                Map<String,String> now=sampleDisplay(readProps());
                String id=scope(before,k),v=raw(before,k);
                if(picture(k)&&ai(now))throw new IOException("已切换到 AI 画质，未写入");
                if(!editable(now,k)||!id.equals(scope(now,k))||!v.equals(raw(now,k)))throw new IOException("配置已变化，请重新确认");
                if("AA".equals(k)&&(!scope(before,"PQ").equals(scope(now,"PQ"))||!Objects.equals(raw(before,"state"),raw(now,"state"))))
                    throw new IOException("游戏状态或图像模式已变化，请重新确认");
                if(i>=0)for(String prop:PROP)if(k.equals("AA")==prop.equals("AA")&&!Objects.equals(raw(now,prop),raw(before,prop)))
                    throw new IOException("关联属性已变化，请重新确认");
                step("调整"+title,display(k,v)+" → "+display(k,to));
                writeOne(now,k,to);
                SystemClock.sleep(350);
                step("复查"+title,"确认设置保持生效，画质模式未改变");
                Map<String,String> after=sampleDisplay(readProps());
                if(!id.equals(scope(after,k))||!to.equals(raw(after,k)))throw new IOException("回读或画质模式不一致，请核对。未自动重试");
                if(picture(k)&&customOn(after)&&!gameValues().edit().putString(k,to).commit())throw new IOException("画质已应用，但无法记住档位");
                String base=records(k).getString(id+".base",v);
                if(base.equals(to))forget(k,id);
                else records(k).edit().putString(id+".base",base).putString(id+".target",to).putBoolean(id+".advanced",advanced).apply();
                msg=title+"已回读   "+display(k,to)+("AA".equals(k)?"    已确认属性，实际效果请看画面":i>=0?"    请重新连接串流验证":"    实际画面请另行验证");error=false;
            }catch(IOException e){msg=e.getMessage();}
            catch(Exception|LinkageError e){msg="接口不可用或权限不足，请核对系统当前值";}
            String result=msg;boolean warn=error;
            ui.post(()->{busy=false;if(!isDestroyed())refresh(result,warn);});
        });
    }
    @Override protected void onResume(){super.onResume();active=true;if(menu!=null)refresh();ui.post(monitor);}
    @Override protected void onPause(){active=false;dlpEpoch++;dlpSample=DLP_NONE;syncDlp(live);if(outputTrial!=null)outputTrial.cancel();ui.removeCallbacks(monitor);super.onPause();}
    @Override protected void onDestroy(){pool.shutdown();super.onDestroy();}
}
