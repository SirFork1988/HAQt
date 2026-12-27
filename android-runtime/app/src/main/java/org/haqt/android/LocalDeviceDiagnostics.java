package org.haqt.android;

import android.util.Log;

/** No exception message, stacktrace, hostname, token, player ID or track data. */
final class LocalDeviceDiagnostics {
    private static final String TAG="HAQtLocalDevice";
    static String code(String stage,Throwable failure) {
        String safeStage=(stage!=null&&stage.matches("[a-z-]{1,32}"))?stage:"unknown";
        StringBuilder out=new StringBuilder(safeStage);
        Throwable current=failure;
        for(int depth=0;current!=null&&depth<4;depth++){
            String type=current.getClass().getSimpleName();
            if(type==null||!type.matches("[a-zA-Z0-9_$]{1,48}"))type="Error";
            out.append('/').append(type);
            Throwable next=current.getCause();
            if(next==current)break;
            current=next;
        }
        return out.toString();
    }
    static String failure(String stage,Throwable error){
        String result=code(stage,error);
        Log.w(TAG,result); // Deliberately no raw throwable or user data.
        return "This Device could not start ("+result+")";
    }
    private LocalDeviceDiagnostics(){}
}
