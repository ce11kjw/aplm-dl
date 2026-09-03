package com.aplm123.dl.test;

final class Json {
    private Json() {}
    static String q(Object o) {
        if (o == null) return "null";
        String s = String.valueOf(o); StringBuilder b = new StringBuilder(s.length()+8).append('"');
        for (int i=0;i<s.length();i++) { char c=s.charAt(i); if(c=='"'||c=='\\') b.append('\\').append(c); else if(c=='\n') b.append("\\n"); else if(c>=32) b.append(c); }
        return b.append('"').toString();
    }
}
