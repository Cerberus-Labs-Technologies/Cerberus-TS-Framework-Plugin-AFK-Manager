import labs.cerberus.ts.*;
import labs.cerberus.ts.event.*;
import labs.cerberus.ts.query.*;
import labs.cerberus.ts.voice.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.io.*;

/** Isolated real-framework harness. No external TeamSpeak connection or credentials. */
public class AfkIntegration {
    static class Query implements QueryConnection {
        volatile boolean open = true;
        final Map<Integer, Map<String,String>> clients = new LinkedHashMap<>();
        final Map<Integer,String> channels = new LinkedHashMap<>(Map.of(1,"Lobby",2,"Talk",3,"Gaming"));
        final List<Map<String,String>> messages = new CopyOnWriteArrayList<>();
        final List<String> moves = new CopyOnWriteArrayList<>();
        Query() {
            client(10,2,"Anne <Admin>",0,false,false,"user-10");
            client(11,2,"Away",0,true,false,"user-11");
            client(12,3,"Idle",900000,false,false,"user-12");
            client(13,1,"Query",900000,true,true,"query");
            client(14,1,"Music",900000,true,false,"music-bot");
            client(15,1,"External",900000,true,false,"external-bot");
        }
        void client(int id,int channel,String name,long idle,boolean away,boolean query,String uid) {
            var row = new HashMap<String,String>();
            row.put("clid",""+id);row.put("cid",""+channel);row.put("client_unique_identifier",uid);
            row.put("client_nickname",name);row.put("client_type",query?"1":"0");
            row.put("client_idle_time",""+idle);row.put("client_away",away?"1":"0");
            row.put("client_output_muted","0");row.put("client_input_muted","0");
            row.put("client_servergroups","8");row.put("client_database_id",""+id);row.put("client_lastconnected","100");
            clients.put(id,row);
        }
        public boolean isOpen(){return open;}
        public boolean getSupportsNotifications(){return true;}
        public AutoCloseable onNotification(kotlin.jvm.functions.Function1<? super QueryNotification,kotlin.Unit> c){return ()->{};}
        public AutoCloseable onDisconnect(kotlin.jvm.functions.Function1<? super Throwable,kotlin.Unit> c){return ()->{};}
        public synchronized QueryResponse execute(QueryCommand command) {
            var p=command.getParameters();List<Map<String,String>> rows=List.of();
            switch(command.getName()) {
                case "version": rows=List.of(Map.of("version","6.0.0-fixture","platform","QA"));break;
                case "whoami": rows=List.of(Map.of("client_id","99","virtualserver_id","1"));break;
                case "clientlist": rows=clients.values().stream().map(Map::copyOf).toList();break;
                case "clientinfo": rows=List.of(Map.copyOf(clients.get(Integer.parseInt(p.get("clid")))));break;
                case "channellist": rows=channels.entrySet().stream().map(e->Map.of("cid",""+e.getKey(),"pid","0","channel_name",e.getValue())).toList();break;
                case "channelcreate": channels.put(9,p.get("channel_name"));rows=List.of(Map.of("cid","9"));break;
                case "clientmove":
                    int id=Integer.parseInt(p.get("clid")), target=Integer.parseInt(p.get("cid"));
                    if(!channels.containsKey(target)) return new QueryResponse(List.of(),new QueryError(768,"invalid channelID",Map.of()));
                    clients.get(id).put("cid",""+target);moves.add(id+":"+target);break;
                case "sendtextmessage": messages.add(Map.copyOf(p));break;
                case "serverinfo": rows=List.of(Map.of("virtualserver_name","AFK integration fixture","virtualserver_status","online"));break;
                case "servergrouplist": rows=List.of(Map.of("sgid","8","name","Guest","type","1"));break;
                case "channelgrouplist": rows=List.of(Map.of("cgid","8","name","Guest","type","1"));break;
                case "use": case "clientupdate": case "servernotifyregister": break;
                default: throw new IllegalStateException("Unexpected query command: "+command.getName());
            }
            return new QueryResponse(rows,new QueryError(0,"ok",Map.of()));
        }
        public void close(){open=false;}
    }
    public static void main(String[] args) throws Exception {
        var base=Files.createTempDirectory("cerberus-afk-integration-");
        var plugins=Files.createDirectories(base.resolve("jars"));var data=base.resolve("data");
        var pluginConfig=data.resolve("plugins/afk-manager/config.yml");Files.createDirectories(pluginConfig.getParent());
        Files.writeString(pluginConfig,"check-interval-seconds: 5\nreturn-grace-seconds: 0\nignore:\n  unique-ids: [external-bot]\n");
        var env=new HashMap<>(System.getenv());
        env.put("CERBERUS_DATA_DIRECTORY",data.toString());env.put("CERBERUS_PLUGIN_DIRECTORY",plugins.toString());
        env.put("CERBERUS_PASSWORD","fixture-only");env.put("CERBERUS_WEB_ENABLED","true");
        env.put("CERBERUS_REST_HOST","127.0.0.1");env.put("CERBERUS_REST_PORT",args.length>0?args[0]:"5181");
        var fixture=new Query();var config=BotConfig.Companion.load(base.resolve("unused.properties"),env);
        try(var bot=new CerberusBot(config,new VoiceProvider() {
            public String getId(){return "afk-fixture";}
            public VoiceConnection connect(String host,int port,String identity,String nickname,String password){
                return new VoiceConnection() {
                    private boolean paused,connected=true;
                    public boolean isConnected(){return connected;}
                    public int getClientId(){return 14;}
                    public boolean getPaused(){return paused;}
                    public void setPaused(boolean value){paused=value;}
                    public int getBufferedPackets(){return 0;}
                    public void move(int channel,String password){}
                    public void sendOpus(byte[] packet){}
                    public void clearAudio(){}
                    public AutoCloseable onOpus(kotlin.jvm.functions.Function2<? super Integer,? super byte[],kotlin.Unit> c){return ()->{};}
                    public void privateMessage(int client,String message){}
                    public void close(){connected=false;}
                };
            }
        },connection->fixture)) {
            var scopes=new HashSet<String>();for(var verb:List.of("GET","POST","DELETE","PUT","PATCH")) {
                scopes.add(verb+" /api/web/*");scopes.add(verb+" /api/plugins/*");
            }
            var admin=bot.getTokens().generate(scopes,Duration.ofHours(1));
            var read=bot.getTokens().generate(Set.of("GET /api/plugins/*","GET /api/web/*"),Duration.ofHours(1));
            bot.start();var deadline=System.nanoTime()+Duration.ofSeconds(20).toNanos();
            while(bot.getState()!=BotState.CONNECTED && !bot.getFailed() && System.nanoTime()<deadline)Thread.sleep(25);
            if(bot.getState()!=BotState.CONNECTED)throw new IllegalStateException("Fixture startup failed");
            bot.getMusic().create("music","fixture.invalid",9987,1,"Music",null,null);
            var mapper=new ObjectMapper();var metadata=base.resolve("metadata.json");
            Files.writeString(metadata,mapper.writeValueAsString(Map.of("url","http://127.0.0.1:"+env.get("CERBERUS_REST_PORT"),"mode","fixture","admin",admin,"read",read,"data",data.toString())));
            metadata.toFile().setReadable(false,false);metadata.toFile().setReadable(true,true);
            System.out.println("READY "+metadata);
            var input=new BufferedReader(new InputStreamReader(System.in));
            for(String line;(line=input.readLine())!=null;) {
                if(line.equals("stop"))break;
                if(line.equals("active")) synchronized(fixture) {
                    fixture.clients.get(11).put("client_away","0");fixture.clients.get(12).put("client_idle_time","0");
                }
                if(line.startsWith("chat ")) {
                    var text=line.substring(5);bot.getCommands().handle(new TextMessage(10,"user-10","Anne <Admin>",1,text));
                }
                if(line.equals("admin"))bot.getPermissions().grantUser("user-10","afkmanager.admin",1);
                if(line.equals("invalid-config"))Files.writeString(pluginConfig,"idle-seconds: -1\n");
                if(line.equals("valid-config"))Files.writeString(pluginConfig,"check-interval-seconds: 5\nidle-seconds: 600\nignore:\n  unique-ids: [external-bot]\n");
                if(line.equals("dump")) synchronized(fixture) {
                    System.out.println("DUMP "+mapper.writeValueAsString(Map.of("moves",fixture.moves,"messages",fixture.messages,"channels",fixture.channels)));
                }
                System.out.println("DONE");
            }
        }
    }
}
