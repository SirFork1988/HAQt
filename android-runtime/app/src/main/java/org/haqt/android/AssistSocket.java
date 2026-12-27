package org.haqt.android;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.*;
import android.util.Base64;
import javax.net.ssl.*;
import org.json.*;
/** Bounded same-origin HA Assist session. Token is used only for the authenticated HA socket. */
final class AssistSocket implements AutoCloseable {
        private final SSLSocket socket;
        private final BufferedInputStream in;
        private final BufferedOutputStream out;
        private volatile long exchangeDeadline=Long.MAX_VALUE;
        AssistSocket(String origin,String token) throws Exception {
            URI endpoint=URI.create(origin);
            String host=endpoint.getHost();
            int port=endpoint.getPort()<0?443:endpoint.getPort();
            Socket tcp=new Socket();
            SSLSocket full=null;
            try {
                tcp.connect(new InetSocketAddress(host,port),5500);
                full=(SSLSocket)((SSLSocketFactory)SSLSocketFactory.getDefault()).createSocket(tcp,host,port,true);
                full.setSoTimeout(8500);
                SSLParameters params=full.getSSLParameters();
                params.setEndpointIdentificationAlgorithm("HTTPS");full.setSSLParameters(params);
                full.startHandshake();
                if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host,full.getSession()))
                    throw new SSLHandshakeException("TLS hostname did not match.");
                socket=full;in=new BufferedInputStream(socket.getInputStream());out=new BufferedOutputStream(socket.getOutputStream());
                byte[] random=new byte[16];RANDOM.nextBytes(random);
                String key=Base64.encodeToString(random,Base64.NO_WRAP);
                String hs="GET /api/websocket HTTP/1.1\r\nHost: "+endpoint.getRawAuthority()+"\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Version: 13\r\nSec-WebSocket-Key: "+key+"\r\n\r\n";
                out.write(hs.getBytes(StandardCharsets.US_ASCII));out.flush();
                exchangeDeadline=android.os.SystemClock.elapsedRealtime()+10000;
                String status=line();
                if(!status.matches("HTTP/1\\.[01] 101(?: .*)?"))throw new IOException("The Home Assistant WebSocket could not be opened.");
                Map<String,String> headers=new HashMap<>();
                for(int i=0;i<60;i++){
                    String field=line();if(field.isEmpty())break;
                    int x=field.indexOf(':');if(x>0)headers.put(field.substring(0,x).trim().toLowerCase(Locale.ROOT),field.substring(x+1).trim());
                    if(i==59)throw new IOException("Too many WebSocket headers.");
                }
                String expected=Base64.encodeToString(MessageDigest.getInstance("SHA-1").digest((key+"258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(StandardCharsets.US_ASCII)),Base64.NO_WRAP);
                if(!expected.equals(headers.get("sec-websocket-accept"))||!"websocket".equalsIgnoreCase(headers.get("upgrade"))||
                    !Arrays.asList(headers.getOrDefault("connection","").toLowerCase(Locale.ROOT).split("\\s*,\\s*")).contains("upgrade")||
                    headers.containsKey("sec-websocket-extensions"))
                    throw new IOException("Home Assistant returned an invalid WebSocket upgrade.");
                exchangeDeadline=android.os.SystemClock.elapsedRealtime()+12000;
                JSONObject greeting=readMessage();if(!"auth_required".equals(greeting.optString("type")))throw new IOException("Home Assistant Assist authentication unavailable.");
                sendJson(new JSONObject().put("type","auth").put("access_token",token));
                if(!"auth_ok".equals(readMessage().optString("type")))throw new IOException("Home Assistant rejected the session.");
                socket.setSoTimeout(70000);exchangeDeadline=android.os.SystemClock.elapsedRealtime()+90000;
            } catch(Exception e) {
                try{if(full!=null)full.close();else tcp.close();}catch(IOException ignored){}
                if(e instanceof SSLException)throw new IOException("Home Assistant's TLS connection could not be verified.");
                if(e instanceof SocketTimeoutException||e instanceof ConnectException||e instanceof UnknownHostException)
                    throw new IOException("Could not reach Home Assistant.");
                throw e;
            }
        }
        private int octet() throws IOException {
            if(android.os.SystemClock.elapsedRealtime()>exchangeDeadline)throw new SocketTimeoutException("Home Assistant did not respond in time.");
            int a=in.read();if(a<0)throw new EOFException("Home Assistant closed the connection.");return a;
        }
        private String line() throws IOException {
            ByteArrayOutputStream s=new ByteArrayOutputStream();
            while(s.size()<2048){
                int a=octet();if(a==13){if(octet()!=10)throw new IOException("Invalid WebSocket header.");return s.toString("US-ASCII");}
                s.write(a);
            }
            throw new IOException("WebSocket header too large.");
        }
        private synchronized void send(int opcode,byte[] payload) throws IOException {
            int length=payload.length;
            if(length>24576)throw new IOException("Request is too large.");
            out.write(0x80|opcode);
            if(length<126)out.write(0x80|length);
            else {out.write(0x80|126);out.write((length>>8)&255);out.write(length&255);}
            byte[] mask=new byte[4];RANDOM.nextBytes(mask);out.write(mask);
            for(int i=0;i<length;i++)out.write(payload[i]^mask[i%4]);out.flush();
        }
        JSONObject readMessage() throws Exception {return readMessage(null);}
        private JSONObject readMessage(byte[] awaitedPong) throws Exception {
            ByteArrayOutputStream msg=new ByteArrayOutputStream();
            boolean assembling=false,pongReceived=false;
            for(int frame=0;frame<128;frame++){
                int a=octet(), b=octet();
                boolean fin=(a&128)!=0;int op=a&15;long size=b&127;
                if((a&112)!=0||(b&128)!=0)throw new IOException("Invalid WebSocket frame.");
                if(size==126)size=(octet()<<8)|octet();
                else if(size==127){
                    size=0;for(int i=0;i<8;i++){size=(size<<8)|octet();if(size>FRAME_LIMIT)throw new IOException("Home Assistant reply is too large.");}
                }
                if(size>FRAME_LIMIT||msg.size()+size>FRAME_LIMIT||(op>=8&&(!fin||size>125)))throw new IOException("Home Assistant reply is too large.");
                byte[] bytes=new byte[(int)size];int pos=0;
                while(pos<bytes.length){
                    if(android.os.SystemClock.elapsedRealtime()>exchangeDeadline)throw new SocketTimeoutException("Home Assistant did not respond in time.");
                    int n=in.read(bytes,pos,Math.min(8192,bytes.length-pos));if(n<0)throw new EOFException();pos+=n;
                }
                if(op==8)throw new EOFException("Home Assistant closed the connection.");
                if(op==9){send(10,bytes);continue;}
                if(op==10){
                    if(awaitedPong!=null&&Arrays.equals(awaitedPong,bytes)){
                        if(!assembling)return null;
                        pongReceived=true;
                    }
                    continue;
                }
                if((op==1&&assembling)||(op==0&&!assembling)||(op!=0&&op!=1))throw new IOException("Unsupported WebSocket message.");
                msg.write(bytes);assembling=!fin;
                if(fin){if(pongReceived)return null;return new JSONObject(msg.toString("UTF-8"));}
            }
            throw new IOException("Home Assistant reply is too fragmented.");
        }

        private static final SecureRandom RANDOM=new SecureRandom();
        private static final int FRAME_LIMIT=1_000_000;
        private void sendJson(JSONObject value)throws Exception {send(1,value.toString().getBytes(StandardCharsets.UTF_8));}
        Object toolQuery(String command,JSONObject args)throws Exception {
            if(!HomeToolsPolicy.query(command,args))throw new IllegalArgumentException("Unsupported Home Tools query.");
            JSONObject message=new JSONObject(args.toString()).put("id",2).put("type",command);socket.setSoTimeout(20000);exchangeDeadline=android.os.SystemClock.elapsedRealtime()+25000;sendJson(message);
            for(int i=0;i<200;i++){
                JSONObject r=readMessage();if(r.optInt("id",-1)!=2||!"result".equals(r.optString("type")))continue;
                if(!r.optBoolean("success",false)){JSONObject error=r.optJSONObject("error");String code=error==null?"unavailable":error.optString("code","unavailable");if(!code.matches("[a-z0-9_]{1,60}"))code="unavailable";throw new HomeToolException(code);}
                return r.opt("result");
            }throw new IOException("No matching Home Assistant response.");
        }
        static final class HomeToolException extends IOException {final String code;HomeToolException(String c){super("Home Assistant could not provide this data ("+c+").");code=c;}}
        interface Listener {void event(String type,JSONObject data) throws Exception;}
        void run(String pipeline,String text,boolean voice,Listener listener)throws Exception{
            if(pipeline==null||!pipeline.matches("[A-Za-z0-9_-]{1,128}")||(!voice&&(text==null||text.trim().isEmpty()||text.length()>1000)))throw new IllegalArgumentException("Invalid Assist request.");
            JSONObject input=voice?new JSONObject().put("sample_rate",16000):new JSONObject().put("text",text.trim());
            sendJson(new JSONObject().put("id",1).put("type","assist_pipeline/run").put("pipeline",pipeline).put("start_stage",voice?"stt":"intent").put("end_stage",voice?"tts":"intent").put("input",input).put("timeout",60));
            for(int i=0;i<400;i++){
                JSONObject m=readMessage();if(m.optInt("id",-1)!=1)continue;
                if("result".equals(m.optString("type"))&&!m.optBoolean("success",false))throw new IOException("Home Assistant could not start the selected pipeline.");
                JSONObject e=m.optJSONObject("event");if(e==null)continue;String t=e.optString("type");JSONObject d=e.optJSONObject("data");if(d==null)d=new JSONObject();listener.event(t,d);
                if("error".equals(t))throw new IOException("Home Assistant Assist reported a pipeline error.");if("run-end".equals(t))return;
            }throw new IOException("Assist response exceeded the event limit.");
        }
        void audio(int handler,byte[] pcm,int count)throws IOException{
            if(handler<0||handler>255||pcm==null||count<0||count>pcm.length||count>16000)throw new IllegalArgumentException("Invalid microphone frame.");
            byte[] packet=new byte[count+1];packet[0]=(byte)handler;System.arraycopy(pcm,0,packet,1,count);send(2,packet);
        }
        @Override public void close(){try{socket.close();}catch(Exception ignored){}}
}
