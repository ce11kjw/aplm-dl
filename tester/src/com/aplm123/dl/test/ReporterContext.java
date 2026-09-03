package com.aplm123.dl.test;

import android.content.Context;

final class ReporterContext {
    private static Context context;
    private ReporterContext() {}
    static synchronized void set(Context c){context=c;Reporter.setContext(c);}
    static synchronized Context get(){return context;}
}
