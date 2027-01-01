using System;
using System.Linq;
using System.IO;
using System.Speech.Recognition;
using System.Speech.Synthesis;
using System.Threading;
using System.Diagnostics;
using System.Collections.Generic;
using System.Reflection;

namespace Skyfall {
partial class App {
    internal void PrepareVoiceCheck(){
        Directory.SetCurrentDirectory(Path.GetDirectoryName(Assembly.GetExecutingAssembly().Location));
        win.Title="Skyfall – Voice check";
        Engine.Model=Engine.Default;LiveChecks.VoiceLab=LiveChecks.SimulateSpeech=LiveChecks.Restricted=true;
        continuous=false;spoken=true;Speaker();New("Talk");
        File.WriteAllText("conversation-check.txt","Synthetic speech input and output. No microphone.\n");
        win.Loaded+=(o,e)=>SetStatus("Talk live starts two generated questions. No microphone, speaker or desktop input.");
    }
    internal void PrepareStopCheck(){
        Directory.SetCurrentDirectory(Path.GetDirectoryName(Assembly.GetExecutingAssembly().Location));
        win.Title="Skyfall – Stop check";LiveChecks.Interrupt=true;
        Engine.Model=Engine.Default;spoken=false;Speaker();
        File.WriteAllText("interruption-check.txt","Input-free interruption checks\n");
        win.Loaded+=(o,e)=>Box("Prompt").Text="Test interruption without sending input to another app.";
    }
    internal void PrepareLiveChecks(){
        win.Title="Skyfall – Windows check";
        Engine.Model=Engine.Default;spoken=false;Speaker();
        LiveChecks.Restricted=true;
        File.WriteAllText("indicator-check.txt","Skyfall desktop QA, synthetic task only\n");
        if(LiveChecks.SpokenLab||Environment.GetCommandLineArgs().Contains("--spoken")){
            LiveChecks.SimulateSpeech=true;
            spoken=true;Speaker();
            win.Loaded+=(o,e)=>SetStatus("Talk uses generated speech to open Calculator. No microphone or speaker.");
            return;
        }
        win.Loaded+=async(o,e)=>{
            bool transfer=Environment.GetCommandLineArgs().Contains("--transfer");
            var lab=Process.Start(new ProcessStartInfo(Assembly.GetExecutingAssembly().Location,transfer?"--fixture --filled":"--fixture"){UseShellExecute=false,WindowStyle=ProcessWindowStyle.Normal});
            LiveChecks.FixtureId=lab.Id;
            win.Closed+=(a,b)=>{try{if(!lab.HasExited)lab.CloseMainWindow();}catch{}lab.Dispose();};
            await System.Threading.Tasks.Task.Delay(1200);
            Box("Prompt").Text=transfer?"Read the current result displayed in Calculator. In Skyfall Lab, replace the existing text in the Notes field with just that number. Tell me when it is there.":"Use the Calculator app to multiply 6 by 7. Then put the result in the Notes field of Skyfall Lab. Tell me when it is there.";
            if(LiveChecks.PageOnly)Box("Prompt").Text="Go forward one page and tell me the new heading and number. Leave the Notes field alone.";
            if(LiveChecks.GuideOnly){
                New("Guide");Box("Prompt").Text="What is the heading and number? Show me which button goes to the next page.";
                if(LiveChecks.WatchOnly){
                    WatchMode(true);Box("Prompt").Text=BarTests.WatchGoal;
                }
            }
            Front();
        };
    }
}
static partial class LiveChecks {
    internal static bool VoiceLab;
    internal static bool SpokenLab;
    internal static int Count;
    internal static MemoryStream Output=new MemoryStream();
    internal static void VoiceLog(string text){File.AppendAllText("conversation-check.txt",text+"\n");}
    static string Words(){
            string words=VoiceLab?(Count++==0?"What is two plus two?":"What comes after that number?"):"Open the calculator";
        if(VoiceLab)VoiceLog("Input "+Count+"   "+words);
        return words;
    }
    internal static IEnumerable<byte[]> SyntheticPcm(string words=null){
        using(var bytes=new MemoryStream())
        using(var voice=new SpeechSynthesizer()){
            voice.SetOutputToAudioStream(bytes,new System.Speech.AudioFormat.SpeechAudioFormatInfo(16000,
                System.Speech.AudioFormat.AudioBitsPerSample.Sixteen,System.Speech.AudioFormat.AudioChannel.Mono));
            voice.Speak(words??Words());voice.SetOutputToNull();
            var all=bytes.ToArray();
            for(int pos=0;pos<all.Length;pos+=Dictation.Chunk){
                byte[] block=new byte[Dictation.Chunk];
                Buffer.BlockCopy(all,pos,block,0,Math.Min(block.Length,all.Length-pos));
                yield return block;
            }
            for(int i=0;i<26;i++)yield return new byte[Dictation.Chunk];
        }
    }
    internal static int LocalRecognition(bool conversation=false){
        string log=conversation?"conversation-speech-check.txt":"local-speech-check.txt";
        File.WriteAllText(log,"English speech pack. Generated PCM only.\n");
        try{
            var load=Stopwatch.StartNew();
            LocalSpeech.Prepare(CancellationToken.None);
            File.AppendAllText(log,"Ready in "+load.ElapsedMilliseconds+" ms\n");
            int fail=0;
            foreach(string sentence in new[]{"What is two plus two?","Add one to that number.","Open the calculator.","Show me the next page.","Read this window.",
                "What comes after that number?","What is the capital of France?","What language is spoken there?","Tell me about the weather.","Write a short story.",
                "Scroll down a little.","What do you see on the screen?","What is the next step?","Please open a new file.","Go back to the last page."}){
                var timer=Stopwatch.StartNew();
                int peak=0;
                var result=LocalSpeech.Recognize(SyntheticPcm(sentence),()=>false,(s,v)=>peak=Math.Max(peak,v),CancellationToken.None,conversation);
                bool exact=sentence.ToLowerInvariant().TrimEnd('.','?')==result.Text.ToLowerInvariant();
                File.AppendAllText(log,(exact?"PASS  ":"CHECK  ")+sentence+" -> "+result.Text+"   "+result.Confidence.ToString("0.00")+"   "+timer.ElapsedMilliseconds+" ms\n");
                if(!exact)File.AppendAllText(log,App.ClearSpeech(true,false,result.Confidence)?"Unexpected high confidence.\n":"Held for review.\n");
                if(!exact||peak==0||result.Text=="")fail++;
            }
            File.AppendAllText(log,fail+" non-exact transcripts or silent inputs out of 15.\n");
            return fail;
        }catch(Exception e){File.AppendAllText(log,e.ToString());return 9;}
    }
    // Diagnostic only. No decoder, transcript, file or network route for the samples.
    internal static int LevelOnly(){
        const string report="input-check.txt";
        try{
            using(var timeout=new CancellationTokenSource(TimeSpan.FromSeconds(4))){
                int peak=Dictation.Measure(timeout.Token);
                File.WriteAllText(report,"Default input: 2 seconds at 16 kHz mono. Peak "+peak+"/100. Audio discarded. No transcription.");
                return 0;
            }
        }catch(Exception ex){File.WriteAllText(report,ex.Message);return 2;}
    }
    internal static bool Interrupt;
    internal static bool PageOnly;
    internal static bool GuideOnly;
    internal static bool WatchOnly;
    internal static bool Restricted;
    internal static bool SimulateSpeech;
    static MemoryStream recording;
    internal static void SpeechInput(SpeechRecognitionEngine engine){
        if(recording!=null)recording.Dispose();
        recording=new MemoryStream();
        using(var voice=new SpeechSynthesizer()){
            voice.SetOutputToWaveStream(recording);voice.Speak(Words());voice.SetOutputToNull();
        }
        recording.Position=0;engine.SetInputToWaveStream(recording);
    }
    internal static int FixtureId;
    public static int Policy(){
        const string file="policy-check.txt";
        File.WriteAllText(file,"Auto decision checks. Synthetic controls only.\n");
        int fail=0;
        Action<bool,string> test=(ok,name)=>{if(!ok)fail++;File.AppendAllText(file,(ok?"OK ":"FAIL ")+name+"\n");};
        var f=Tests.Card(0);f.Active=true;
        var nav=f.Controls.First(c=>c.Role=="Button");var button=new Step{Kind="click",Control=nav};
        test(ActionPolicy.Routine(button,f),"Known Next navigation");
        foreach(var label in new[]{"Send","Confirm","Delete","Save","Submit","Share","Buy","Publish","Pay","Install","Finish","Clear data","Allow","Transfer","Sign in","Start process","Send now","Unrecognized"}){
            nav.Name=label;test(!ActionPolicy.Routine(button,f),"Keep review for "+label);
        }
        nav.Name="Next";f.Window.App="chrome";
        test(!ActionPolicy.Routine(button,f),"Website click requires review");f.Window.App="Lab";
        test(!ActionPolicy.Routine(new Step{Kind="click",X=40,Y=40},f),"Unlabeled pointer location needs review");
        test(!ActionPolicy.Routine(new Step{Kind="key",Text="ENTER"},f),"Enter needs review");
        test(!ActionPolicy.Routine(new Step{Kind="key",Text="CTRL+S"},f),"Save shortcut needs review");
        test(!ActionPolicy.Routine(new Step{Kind="replace",Text="42"},f),"Overwrites need review");
        f.Focused="edit";f.FocusLabel=f.Controls.Single(c=>c.Role=="Edit").Describe();f.CanType=true;f.EditableValue="";
        var typing=new Step{Kind="type",Text="42"};
        test(ActionPolicy.Routine(typing,f,"Enter 42"),"Explicit short text in an empty Notes field");
        test(!ActionPolicy.Routine(typing,f,"Enter the result","74"),"No inferred or conflicting text");
        test(ActionPolicy.Routine(typing,f,"Enter the result","42"),"Reviewed value can enter empty field");
        f.EditableValue="Pending";test(!ActionPolicy.Routine(typing,f,"Enter 42"),"Populated field needs review");
        var calc=new Target{App="Calculator",Title="Calculator",IsCalculator=true};
        var apps=new List<Target>{calc};
        test(!ActionPolicy.MaySwitch("Look at this",calc,apps),"No automatic unrelated app switch");
        var panel=Tests.Card(0);panel.Active=true;
        test(ActionPolicy.HasLabels(panel),"Small active native panel can use visible labels");
        panel.Active=false;test(!ActionPolicy.HasLabels(panel),"Inactive panel cannot take the fast path");
        panel.Active=true;panel.PartialTree=true;test(!ActionPolicy.HasLabels(panel),"Incomplete UI data needs a fresh visual plan");
        panel.PartialTree=false;panel.Window.App="msedge";test(!ActionPolicy.HasLabels(panel),"Browsers retain the full planning path");
        panel.Window.App="Lab";panel.Captions.Add("Account password");
        test(!ActionPolicy.HasLabels(panel),"Sensitive context excludes the label shortcut");
        panel.Captions.RemoveAt(1);
        panel.Controls.Add(panel.Controls[0]);test(!ActionPolicy.HasLabels(panel),"Repeated names rule out a shortcut");
        panel=Tests.Card(0);var shifted=Tests.Card(0);shifted.Captions[0]="New label";
        test(!panel.Same(shifted),"Stale labels invalidate a proposed action");
        test(ActionPolicy.MaySwitch("Use Calculator",calc,apps),"Named Calculator eligible");
        var pad=new Frame{Window=calc,Title="Calculator",Active=true,Readout="Display is 0"};
        foreach(string name in new[]{"Nine","Plus","Five","Equals","Multiply by","Seven","Six"})pad.Controls.Add(new ControlInfo{Role="Button",Name=name,Id=pad.Controls.Count+1});
        var fast=new FastPlan();test(!fast.Schedule(pad,"67;clear"),"Malformed sequence rejected");
        test(fast.Schedule(pad,"9+5"),"Short expression maps to known keypad");
        pad.Readout="Display is 8";test(!fast.CheckResult(pad),"Unexpected display blocks queue");
        foreach(string n in new[]{"9","9","5","14"}){pad.Readout="Display is "+n;test(fast.CheckResult(pad),"Calculated state "+n);}
        var apps2=new List<Target>{new Target{App="Notes",Title="Draft one"},new Target{App="notes",Title="Draft two"},new Target{App="Notes",Launch="placeholder"}};
        string desc=Computer.DescribeCatalog(apps2);
        test(!desc.Contains("Draft")&&desc.Contains("window 2 of 2"),"No unselected titles given to Qwen");
        test(Step.Decode("{\"action\":\"switch\",\"id\":1}",null,apps2).Kind=="ask","Ambiguous windows require selection");
        test(Step.Decode("{\"action\":\"switch\",\"id\":3}",null,apps2).Destination==apps2[2],"Launch entry stays distinct");
        var scroll=Step.Decode("{\"action\":\"up\"}",f,apps);
        test(scroll.X==500&&scroll.Y==500&&scroll.Routine(f),"Default scroll centered");
        scroll=Step.Decode("{\"action\":\"down\",\"x\":0,\"y\":0}",f,apps);
        test(scroll.X==500&&scroll.Y==500,"Zero pair selects center");
        scroll=Step.Decode("{\"action\":\"down\",\"x\":850,\"y\":450}",f,apps);
        test(scroll.X==850&&scroll.Y==450&&!scroll.Routine(f),"Pane scroll preserved for review");
        foreach(string part in new[]{"\"x\":30","\"x\":0,\"y\":300","\"x\":1000,\"y\":40"}){
            bool invalid=false;try{Step.Decode("{\"action\":\"down\","+part+"}",f,apps);}catch(InvalidOperationException){invalid=true;}
            test(invalid,"Reject invalid scroll "+part);
        }
        var field=Tests.Card(0);field.Active=true;field.Focused=f.Focused;field.EditableValue="42";
        test(App.VerifiedEntry(f,field,typing,true,null),"Matching focused field readback");
        field.Focused="other";test(!App.VerifiedEntry(f,field,typing,true,null),"Reject changed field on readback");
        field.Focused=f.Focused;field.EditableValue=null;
        test(!App.VerifiedEntry(f,field,typing,true,null),"Pause on unavailable readback");
        field.EditableValue="24";test(!App.VerifiedEntry(f,field,typing,true,null),"Pause on different text");
        var origin=new System.Drawing.Point(-320,500);
        test(!PointerLease.Displaced(origin,new System.Drawing.Point(-316,499)),"Ignore slight mouse jitter");
        test(PointerLease.Displaced(origin,new System.Drawing.Point(-302,512)),"Detect deliberate pointer move");
        var second=new System.Drawing.Rectangle(-2560,-360,2560,1440);
        var borders=DesktopGlow.Regions(second,1.5);
        test(borders.Length==4&&borders.All(x=>second.Contains(x))&&borders[0].Width==2560&&borders[3].Right==0&&borders[1].Bottom==1080&&borders[2].Width==27,"Edge placement for negative display origin at 150 percent");
        File.AppendAllText(file,"Failures: "+fail+"\n");return fail;
    }
    public static int CheckCalculator(){
        const string log="calculator-check.txt";
        File.WriteAllText(log,"Calculator control inspection\n");
        try{
            var w=Targets(null).Single(t=>t.App=="Calculator"&&t.Launch==null);
            File.AppendAllText(log,"Hosted content bound to frame: "+(w.ContentHandle!=IntPtr.Zero)+"\n");
            var timer=Stopwatch.StartNew();var f=Computer.Capture(w,true);
            File.AppendAllText(log,"Readout: "+f.Readout+"\n");
            File.AppendAllText(log,"Duration "+timer.ElapsedMilliseconds+" ms. Controls:\n"+f.Labels()+"\nFocus: "+f.FocusLabel+"\nDistinct sample colors: "+f.Sample.Distinct().Count()+"\n");
            File.WriteAllBytes("calculator-sample.jpg",f.Picture);
            return f.Controls.Count>10?0:2;
        }catch(Exception ex){ File.AppendAllText(log,ex.ToString());return 1; }
    }
    internal static List<Target> Targets(Target current){
        if(PageOnly)return Computer.Windows().Where(w=>w.Pid==FixtureId&&w.Title=="Skyfall Lab"&&(current==null||current.Handle!=w.Handle)).ToList();
        var list=Computer.Windows().Where(t=>(t.Pid==FixtureId&&t.Title=="Skyfall Lab")||
            (t.Title=="Calculator"&&(t.App=="ApplicationFrameHost"||t.App.StartsWith("Calculator")))).ToList();
        foreach(var t in list)t.App=t.Title;
        if(!list.Any(t=>t.Title=="Calculator"))list.AddRange(Computer.Launchers().Where(t=>t.App=="Calculator"));
        return list.Where(t=>current==null||t.Handle!=current.Handle).ToList();
    }
    public static int Voice(){
        int fail=0;
        const string file="voice-check.txt";
        File.WriteAllText(file,"Independent voice checks\n");
        Action<string> log=s=>File.AppendAllText(file,s+Environment.NewLine);
        // Measure device input only. Never inspect, retain or forward a live speech result.
        try{
            using(var mic=App.NewRecognizer()){
                int events=0,peak=0;
                mic.AudioLevelUpdated+=(o,e)=>{Interlocked.Increment(ref events);peak=Math.Max(peak,e.AudioLevel);};
                mic.SetInputToDefaultAudioDevice();
                mic.RecognizeAsync(RecognizeMode.Multiple);
                Thread.Sleep(2300);
                var elapsed=mic.AudioPosition.TotalMilliseconds;
                mic.RecognizeAsyncCancel();
                Thread.Sleep(450);mic.SetInputToNull();
                log("Default microphone stream "+elapsed.ToString("0")+" ms, "+events+" level events, peak "+peak+"/100.");
                if(elapsed<300&&events<3)throw new Exception("No audio samples reached the recognizer.");
            }
        }catch(Exception e){log("Default input failed: "+e.Message);fail++;}
        try{
            using(var voice=new SpeechSynthesizer())
            using(var wav=new MemoryStream())
            using(var dictation=App.NewRecognizer()){
                voice.SetOutputToWaveStream(wav);voice.Speak("Open the calculator");voice.SetOutputToNull();
                wav.Position=0;dictation.SetInputToWaveStream(wav);var match=dictation.Recognize();
                log("Synthetic dictation only: "+(match==null?"no words":match.Text+" ("+match.Confidence.ToString("0.00")+")"));
                if(match==null||match.Text.IndexOf("calculator",StringComparison.OrdinalIgnoreCase)<0)throw new Exception("Unexpected transcript.");
            }
        }catch(Exception e){log("Synthesis/dictation failed: "+e.Message);fail++;}
        try{
            using(var speaker=new SpeechSynthesizer()){
                speaker.SetOutputToDefaultAudioDevice();speaker.Speak("Skyfall voice test.");
                log("Default speaker playback completed.");
            }
        }catch(Exception e){log("Default output failed: "+e.Message);fail++;}
        log("Failures: "+fail);return fail;
    }
}
}
