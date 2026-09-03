package com.aplm123.dl.test;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import java.util.HashMap;
import java.util.Map;

final class Reporter {
    private static final Map<String,Long> LAST = new HashMap<>();
    private static Context context;
    private Reporter() {}
    static synchronized void setContext(Context c) { context=c; }
    static synchronized void send(Context ignored,String kind,String payload,long minGap) {
        Context c=context; if(c==null || payload==null)return;
        long now=SystemClock.elapsedRealtime(); String key=c.getPackageName()+kind; Long last=LAST.get(key);
        if(last!=null && minGap>0 && now-last<minGap)return; LAST.put(key,now);
        Intent i=new Intent("com.aplm123.dl.test.REPORT");
        i.setComponent(new ComponentName("com.aplm123.dl.test","com.aplm123.dl.test.ReportReceiver"));
        i.putExtra("token","aplm-test-report-v1-8hosts");i.putExtra("host",c.getPackageName());i.putExtra("kind",kind);i.putExtra("payload",payload);c.sendBroadcast(i);
    }
}
