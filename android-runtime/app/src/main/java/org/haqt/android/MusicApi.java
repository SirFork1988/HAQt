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

/** Purpose-built bounded MA JSON transport. Each session uses trusted platform TLS. */
final class MusicApi {
    final String origin;
    private final String token;
    private MusicCommandLane control;
    private static final SecureRandom RANDOM=new SecureRandom();
    private static final int FRAME_LIMIT=2_000_000;
    private static final Set<String> COMMANDS=new HashSet<>(Arrays.asList("players/all","players/get","player_queues/all","player_queues/get_active_queue","time","providers","music/get_library_item","music/library/add_item","music/library/remove_item","music/favorites/set_item","ai_radio/hosts/list","ai_radio/stations/save","music_quiz/available_quiz_types","music_quiz/playback_options","music_quiz/create",
        "player_queues/items","player_queues/play_media","player_queues/shuffle","player_queues/repeat","player_queues/crossfade","player_queues/autoplay",
        "players/cmd/seek","players/cmd/volume_mute",
        "metadata/get_track_lyrics","music/search","music/genres/tracks","music/albums/album_tracks","music/artists/artist_tracks","music/artists/artist_albums","music/artists/get","music/playlists/playlist_tracks",
        "music/playlists/library_items","music/artists/library_items","music/albums/library_items",
        "music/tracks/library_items","music/radios/library_items","players/cmd/previous","players/cmd/next",
        "players/cmd/play","players/cmd/pause","players/cmd/play_pause","players/cmd/stop","players/cmd/volume_set","sendspin/pair_web_player"));
    MusicApi(String origin,String token) {
        this.origin=HomeApi.normalizeOrigin(origin);
        if(token==null||token.length()<12||token.length()>4096||!token.matches("[a-zA-Z0-9._~+/=-]+"))
            throw new IllegalArgumentException("Enter a Music Assistant access token.");
        this.token=token;
    }
    synchronized MusicCommandLane controlLane(){
        if(control==null)control=new MusicCommandLane(this::open);
        return control;
    }
    synchronized void closeControl(){
        MusicCommandLane old=control;control=null;
        if(old!=null)old.close();
    }
    // Package-private and only used for explicit foreground local-player registration via the same trusted origin.
    String localPlayerToken(){return token;}
    void approveLocalPairing(String proof) throws Exception {
        if(proof==null||proof.length()<12||proof.length()>4096)throw new IllegalArgumentException("Invalid local pairing proof");
        try(Session s=open()){s.call("sendspin/pair_web_player",new JSONObject().put("pairing_token",proof));}
    }
    Session open() throws Exception {
        Session s=new Session(origin);
        try {
            JSONObject info=s.readMessage();
            int schema=info.optInt("schema_version",0);
            if(!info.has("server_version")||!info.has("server_id")||(schema>0&&schema<133))
                throw new IOException("This Music Assistant API is not supported by this build.");
            JSONObject auth=new JSONObject().put("token",token).put("device_name","HAQt Android");
            Object r=s.exchange("auth",auth);
            if(!(r instanceof JSONObject)||((JSONObject)r).isNull("user"))
                throw new IOException("Music Assistant did not accept the access token.");
            return s;
        } catch(Exception e) {s.close();throw e;}
    }
    static final class Session implements MusicCommandLane.Wire {
        private final SSLSocket socket;
        private final BufferedInputStream in;
        private final BufferedOutputStream out;
        private long exchangeDeadline=Long.MAX_VALUE;
        Session(String origin) throws Exception {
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
                String hs="GET /ws HTTP/1.1\r\nHost: "+endpoint.getRawAuthority()+"\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Version: 13\r\nSec-WebSocket-Key: "+key+"\r\n\r\n";
                out.write(hs.getBytes(StandardCharsets.US_ASCII));out.flush();
                exchangeDeadline=android.os.SystemClock.elapsedRealtime()+10000;
                String status=line();
                if(!status.matches("HTTP/1\\.[01] 101(?: .*)?"))throw new IOException("The Music Assistant WebSocket could not be opened.");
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
                    throw new IOException("Music Assistant returned an invalid WebSocket upgrade.");
                exchangeDeadline=android.os.SystemClock.elapsedRealtime()+11000;
            } catch(Exception e) {
                try{if(full!=null)full.close();else tcp.close();}catch(IOException ignored){}
                if(e instanceof SSLException)throw new IOException("Music Assistant's TLS connection could not be verified.");
                if(e instanceof SocketTimeoutException||e instanceof ConnectException||e instanceof UnknownHostException)
                    throw new IOException("Could not reach Music Assistant.");
                throw e;
            }
        }
        private int octet() throws IOException {
            if(android.os.SystemClock.elapsedRealtime()>exchangeDeadline)throw new SocketTimeoutException("Music Assistant did not respond in time.");
            int a=in.read();if(a<0)throw new EOFException("Music Assistant closed the connection.");return a;
        }
        private String line() throws IOException {
            ByteArrayOutputStream s=new ByteArrayOutputStream();
            while(s.size()<2048){
                int a=octet();if(a==13){if(octet()!=10)throw new IOException("Invalid WebSocket header.");return s.toString("US-ASCII");}
                s.write(a);
            }
            throw new IOException("WebSocket header too large.");
        }
        private void send(int opcode,byte[] payload) throws IOException {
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
                    size=0;for(int i=0;i<8;i++){size=(size<<8)|octet();if(size>FRAME_LIMIT)throw new IOException("Music Assistant reply is too large.");}
                }
                if(size>FRAME_LIMIT||msg.size()+size>FRAME_LIMIT||(op>=8&&(!fin||size>125)))throw new IOException("Music Assistant reply is too large.");
                byte[] bytes=new byte[(int)size];int pos=0;
                while(pos<bytes.length){
                    if(android.os.SystemClock.elapsedRealtime()>exchangeDeadline)throw new SocketTimeoutException("Music Assistant did not respond in time.");
                    int n=in.read(bytes,pos,Math.min(8192,bytes.length-pos));if(n<0)throw new EOFException();pos+=n;
                }
                if(op==8)throw new EOFException("Music Assistant closed the connection.");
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
            throw new IOException("Music Assistant reply is too fragmented.");
        }
        private Object exchange(String command,JSONObject args) throws Exception {
            boolean pairing="sendspin/pair_web_player".equals(command);
            // Server may spend ten seconds waiting for registration before the pairing exchange.
            if(pairing)socket.setSoTimeout(35000);
            exchangeDeadline=android.os.SystemClock.elapsedRealtime()+(pairing?45000:13000);
            String id=UUID.randomUUID().toString();
            JSONObject envelope=new JSONObject().put("command",command).put("message_id",id).put("args",args);
            send(1,envelope.toString().getBytes(StandardCharsets.UTF_8));
            for(int i=0;i<160;i++){
                JSONObject r=readMessage();
                if(!id.equals(r.optString("message_id")))continue;
                if(r.has("error_code")||r.has("error")){
                    if("auth".equals(command))throw new IOException("Music Assistant rejected the access token.");
                    throw new MusicCommandLane.Rejected();
                }
                return r.opt("result");
            }
            throw new IOException("No matching Music Assistant response.");
        }
        Object call(String command,JSONObject args) throws Exception {
            if(!COMMANDS.contains(command))throw new IllegalArgumentException("Unsupported Music Assistant command.");
            return exchange(command,args);
        }
        @Override public void command(String name,String immutableArgs) throws Exception {
            call(name,new JSONObject(immutableArgs));
        }
        @Override public void ping() throws Exception {
            byte[] nonce=new byte[8];RANDOM.nextBytes(nonce);
            int timeout=socket.getSoTimeout();
            try{
                // A short non-mutating transport heartbeat; never queue a player
                // command behind a long health probe.
                socket.setSoTimeout(1200);
                exchangeDeadline=android.os.SystemClock.elapsedRealtime()+1500;
                send(9,nonce);
                for(int i=0;i<160;i++)if(readMessage(nonce)==null)return;
                throw new IOException("Music Assistant heartbeat was not acknowledged");
            }finally{if(!socket.isClosed())socket.setSoTimeout(timeout);}
        }
        @Override public void close(){try{socket.close();}catch(IOException ignored){}}
    }
}
