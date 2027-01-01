using System;
using System.Text;
using System.IO;
using System.Linq;
using System.Diagnostics;
using System.Threading;
using System.Threading.Tasks;
using System.Net;
using System.Collections.Generic;
using System.Web.Script.Serialization;
using Map = System.Collections.Generic.Dictionary<string,object>;

namespace Skyfall {
public class Turn {
    public string role { get;set; }
    public string content { get;set; }
    public Turn() {}
    public Turn(string r,string c) { role=r; content=c; }
}
public class Conversation {
    public string mode { get;set; }
    public List<Turn> turns { get;set; }
    public Conversation(){ turns=new List<Turn>(); mode="Talk"; }
    public string Title() {
        string name=turns.Count==0?"New chat":turns[0].content.Replace('\n',' ').Replace('\r',' ');
        return name.Substring(0, Math.Min(60,name.Length));
    }
}
static class Engine {
    public const string Default="skyfall-qwen3vl-iq4:latest";
    public static readonly string Data=Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),"SkyfallWindows");
    public static string Model=Default;
    public static JavaScriptSerializer Json() { return new JavaScriptSerializer{MaxJsonLength=16777216}; }
    public static string Stringify(object data) {return Json().Serialize(data);}
    public static Map Parse(string s) {return Json().Deserialize<Map>(s);}
    public static string Get(Map m,string key){object o;return m!=null&&m.TryGetValue(key,out o)&&o!=null?o.ToString():"";}
    static HttpWebRequest Request(string path){
        var r=(HttpWebRequest)WebRequest.Create("http://127.0.0.1:11434/api/"+path);
        r.Proxy=null; r.AllowAutoRedirect=false; r.Timeout=120000; r.ReadWriteTimeout=120000;
        r.ContentType="application/json";r.KeepAlive=true;
        return r;
    }
    static void Body(HttpWebRequest r,object input){
        byte[] b=Encoding.UTF8.GetBytes(Stringify(input));r.Method="POST";r.ContentLength=b.Length;
        using(var s=r.GetRequestStream())s.Write(b,0,b.Length);
    }
    static string Fetch(string url,object data){
        var r=Request(url);r.Timeout=5500;
        if(data!=null)Body(r,data);
        using(var p=r.GetResponse())using(var reader=new StreamReader(p.GetResponseStream()))return reader.ReadToEnd();
    }
    public static void Preload(string id){
        try{
            Check(id,true);
            var r=Request("generate");r.Timeout=60000;
            Body(r,new{model=id,prompt="",stream=false,keep_alive="15m",options=new{num_ctx=8192}});
            using(var p=r.GetResponse())using(var reader=new StreamReader(p.GetResponseStream()))reader.ReadToEnd();
        }catch(WebException){}catch(InvalidOperationException){}catch(IOException){}
    }
    // The default Skyfall preset can occupy most of a laptop GPU. An empty
    // generate request with keep_alive=0 releases its transient cache. No
    // model files, server settings or unrelated Ollama presets are touched.
    internal static bool IsSkyfallCache(Map info){
        return info!=null&&Get(info,"name")==Default&&Get(info,"model")==Default&&
            !info.ContainsKey("remote_host")&&!info.ContainsKey("remote_model");
    }
    internal static bool ReleasePreset(CancellationToken token){
        try{
            token.ThrowIfCancellationRequested();
            var status=Request("ps");status.Timeout=status.ReadWriteTimeout=1400;
            Map list;
            using(var response=status.GetResponse())using(var reader=new StreamReader(response.GetResponseStream()))list=Parse(reader.ReadToEnd());
            object rows;
            if(!list.TryGetValue("models",out rows)||!(rows is System.Collections.IEnumerable)||
               !((System.Collections.IEnumerable)rows).OfType<Map>().Any(IsSkyfallCache))return false;
            token.ThrowIfCancellationRequested();
            var release=Request("generate");release.Timeout=release.ReadWriteTimeout=5500;
            using(token.Register(release.Abort)){
                Body(release,new{model=Default,stream=false,keep_alive=0});
                using(var response=release.GetResponse())using(var reader=new StreamReader(response.GetResponseStream()))
                    return Get(Parse(reader.ReadToEnd()),"done_reason")=="unload";
            }
        }catch(WebException){}catch(InvalidOperationException){}catch(IOException){}catch(ArgumentException){}
        token.ThrowIfCancellationRequested();
        return false;
    }
    public static List<string> Models(){
        var tags=Parse(Fetch("tags",null));
        var result=new List<string>();
        foreach(Map t in (System.Collections.IEnumerable)tags["models"]){
            string id=Get(t,"name");
            if(id.Length>0 && id.IndexOf("cloud",StringComparison.OrdinalIgnoreCase)<0 &&
                System.Text.RegularExpressions.Regex.IsMatch(id,@"^[A-Za-z0-9][A-Za-z0-9_.:/-]*$") && !t.ContainsKey("remote_host")&&!t.ContainsKey("remote_model"))result.Add(id);
        }
        return result;
    }
    public static void Check(string id,bool image){
        var info=Parse(Fetch("show",new{model=id}));
        if (info.ContainsKey("remote_model")||info.ContainsKey("remote_host")||!info.ContainsKey("model_info"))throw new InvalidOperationException("Choose an installed local model.");
        if(image&&(!info.ContainsKey("capabilities")||!Stringify(info["capabilities"]).Contains("\"vision\"")))
            throw new InvalidOperationException("Switch to Skyfall Qwen Vision for a screen or picture.");
    }
    public static Task<string> Ask(string instructions,List<Turn> history,string prompt,string image,object format,
        Action<string> progress,CancellationToken ct){
        string id=Model;
        return Task.Run(delegate{
            ct.ThrowIfCancellationRequested();
            Check(id,image!=null);
            var messages=new List<object>();
            messages.Add(new Turn("system",instructions));
            int size=0;
            var previous=new List<Turn>();
            foreach(var t in history.AsEnumerable().Reverse().Take(16)){
                size+=t.content.Length;if(size>11000)break;
                previous.Insert(0,t);
            }
            if(previous.Count>0&&previous[0].role!="user")previous.RemoveAt(0);
            messages.AddRange(previous);
            var last=new Map{{"role","user"},{"content",prompt}};
            if(image!=null) last["images"]=new[]{image};
            messages.Add(last);
            var data=new Map{{"model",id},{"messages",messages},{"stream",true},{"keep_alive","15m"},
                {"options",new{temperature=format==null?0.24:0.06,num_ctx=8192,num_predict= format==null?2048:500,seed=format==null?-1:123}}};
            if(id.IndexOf("qwen3",StringComparison.OrdinalIgnoreCase)>=0)data["think"]=false;
            if(format!=null)data["format"]=format;
            var r=Request("chat");
            using(ct.Register(r.Abort)){
                try{
                    Body(r,data);
                    using(var resp=r.GetResponse())using(var reader=new StreamReader(resp.GetResponseStream(),Encoding.UTF8)){
                        var result=new StringBuilder();string line;bool done=false;var timer=new Stopwatch();
                        while((line=reader.ReadLine())!=null){
                            ct.ThrowIfCancellationRequested();if(line.Length==0)continue;
                            var packet=Parse(line);
                            if(packet.ContainsKey("error"))throw new InvalidOperationException(Get(packet,"error"));
                            if(packet.ContainsKey("message"))result.Append(Get(packet["message"] as Map,"content"));
                            if(result.Length>0 && (timer.ElapsedMilliseconds>=48||timer.IsRunning==false)){progress(result.ToString());timer.Restart();}
                            if(Get(packet,"done")=="True"){
                                if(Get(packet,"done_reason")=="length"){
#if TEST
                                    if(Environment.GetCommandLineArgs().Contains("--plan"))File.AppendAllText("plan-test.txt",result.ToString()+"\n");
#endif
                                    throw new InvalidOperationException("The answer reached its limit. Try a smaller change.");
                                }
                                done=true;break;
                            }
                        }
                        if(!done||result.Length==0)throw new IOException("Ollama did not finish its answer.");
                        progress(result.ToString());return result.ToString().Trim();
                    }
                }catch(WebException ex){
                    ct.ThrowIfCancellationRequested();
                    if(ex.Response!=null)using(var stream=new StreamReader(ex.Response.GetResponseStream())) {
                        var msg=Get(Parse(stream.ReadToEnd()),"error");if(msg.Length>0)throw new InvalidOperationException(msg);
                    }
                    throw;
                }
            }
        },ct);
    }
    public static string OpenCodePath {
        get {
            var root=Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData);
            return new[]{Path.Combine(root,@"npm\node_modules\@opencode\cli\bin\opencode.exe"),
              Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.UserProfile),".opencode","bin","opencode.exe")}.FirstOrDefault(File.Exists);
        }
    }
    public static Task<string> Code(string prompt,Action<string> progress,CancellationToken ct) {
        var id=Model;
        return Task.Run(delegate {
            var exe=OpenCodePath;
            if(exe==null)throw new InvalidOperationException("OpenCode is unavailable. Select Direct Qwen to write code.");
            if(!Models().Contains(id))throw new InvalidOperationException("Select an installed local model.");
            Check(id,false);
            var home=Path.Combine(Data,"OpenCode");
            Directory.CreateDirectory(home);
            string dir=Path.Combine(home,"task-"+Guid.NewGuid().ToString("N"));
            Directory.CreateDirectory(dir);
            var start=new ProcessStartInfo(exe,"run --standalone --archived --format json --model skyfall/"+id){
                UseShellExecute=false, CreateNoWindow=true,WorkingDirectory=dir,
                RedirectStandardInput=true,RedirectStandardOutput=true,RedirectStandardError=true,
                StandardOutputEncoding=Encoding.UTF8,StandardErrorEncoding=Encoding.UTF8
            };
            var env=start.EnvironmentVariables;
            var keep=new[]{"SYSTEMROOT","WINDIR","TEMP","TMP","PATH","PATHEXT","COMSPEC","PROCESSOR_ARCHITECTURE","NUMBER_OF_PROCESSORS","PROGRAMDATA","PROGRAMFILES","SYSTEMDRIVE","OS"};
            foreach(var k in env.Keys.Cast<string>().ToList())if(!keep.Contains(k.ToUpperInvariant()))env.Remove(k);
            env["HOME"]=env["USERPROFILE"]=home;
            env["APPDATA"]=Path.Combine(home,"roaming");env["LOCALAPPDATA"]=Path.Combine(home,"local");
            foreach(string f in new[]{"DATA","CONFIG","CACHE","STATE"})env["XDG_"+f+"_HOME"]=Path.Combine(home,f.ToLowerInvariant());
            foreach(string f in new[]{"AUTOUPDATE","MODELS_FETCH","CLAUDE_CODE","DEFAULT_PLUGINS","PROJECT_CONFIG"})env["OPENCODE_DISABLE_"+f]="1";
            var provider=new { npm="@ai-sdk/openai-compatible", name="Windows Ollama", options=new {baseURL="http://127.0.0.1:11434/v1",apiKey="ollama"}, models=new Map{{id,new{name=id,limit=new{context=8192,output=3072}}}}};
            env["OPENCODE_CONFIG_CONTENT"]=Stringify(new{autoupdate=false,share="disabled",permission=new Map{{"*","deny"}},enabled_providers=new[]{"skyfall"},provider=new{skyfall=provider},model="skyfall/"+id,small_model="skyfall/"+id});
            using(var proc=new Process{StartInfo=start}){
                ct.ThrowIfCancellationRequested();
                proc.Start();
                using(ct.Register(delegate {try{if(!proc.HasExited)proc.Kill();}catch{}})){
                    proc.ErrorDataReceived+=(o,e)=>{};proc.BeginErrorReadLine();
                    var bytes=Encoding.UTF8.GetBytes(prompt+"\n");
                    proc.StandardInput.BaseStream.Write(bytes,0,bytes.Length);proc.StandardInput.Close();
                    var output=new StringBuilder();string line;
                    while((line=proc.StandardOutput.ReadLine())!=null){
                        ct.ThrowIfCancellationRequested();
                        if(!line.StartsWith("{"))continue;
                        var packet=Parse(line);
                        if(Get(packet,"type")=="error")throw new IOException("OpenCode could not run this request. Switch to Direct or check the local model.");
                        if(Get(packet,"type")!="text"||!packet.ContainsKey("part"))continue;
                        output.AppendLine(Get(packet["part"] as Map,"text"));progress(output.ToString());
                    }
                    proc.WaitForExit();
                    ct.ThrowIfCancellationRequested();
                    if(output.Length==0||proc.ExitCode!=0)throw new IOException("OpenCode ended without a complete reply. Try Direct.");
                    try{Directory.Delete(dir,false);}catch{}
                    return output.ToString().Trim();
                }
            }
        },ct);
    }
}
}
