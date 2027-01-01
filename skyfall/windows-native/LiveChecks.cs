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
    internal void PrepareLaunchCheck(){
        Directory.SetCurrentDirectory(Path.GetDirectoryName(Assembly.GetExecutingAssembly().Location));
        win.Title="Skyfall – Windows check";LiveChecks.Restricted=LiveChecks.LaunchLab=true;
        Engine.Model=Engine.Default;spoken=false;Speaker();
        File.WriteAllText("indicator-check.txt","Single-app activation check\n");
        win.Loaded+=(o,e)=>Box("Prompt").Text="Please open Paint.";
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
            if(LiveChecks.ReviewLab||LiveChecks.ReachLab){
                // Make an ordinary action require review on purpose. Use only our own
                // synthetic card, never whatever window happens to have focus.
                preferAuto=LiveChecks.ReachLab;
                if(LiveChecks.ReviewLab)Box("Prompt").Text="Please complete this card for me and tell me the final heading and number when it's done.";
                var card=LiveChecks.Targets(null).SingleOrDefault();
                if(card==null){SetStatus("Test card unavailable.");return;}
                await Inspect(card);
            }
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
    internal static bool ReviewLab;
    internal static bool ReachLab;
    internal static bool LaunchLab;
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
    static void HandoffChecks(Action<bool,string> test){
        var at=new System.Drawing.Point(80,80);
        var lease=new PointerLease(()=>at);
        Func<bool> inputBlocked=()=>{
            try{lease.Check(CancellationToken.None);return false;}catch(InvalidOperationException){return true;}
        };
        lease.Arm();lease.Think();at.Offset(640,310);
        test(!lease.Moved&&lease.ReviewNeeded&&inputBlocked(),"Early reach during planning pauses for the forthcoming review");
        lease.Review();at.Offset(-400,220);
        test(lease.Waiting&&!lease.Moved&&!lease.ReviewNeeded&&inputBlocked(),"Moving across the desktop toward Allow is never takeover");
        for(int i=0;i<90;i++){at.Offset(8,-4);if(lease.Moved)throw new Exception("Unexpected review cancellation");}
        test(!lease.Settle(90000,false)&&lease.Waiting,"No timeout or mouse motion grants control");
        lease.Return();
        test(!lease.Settle(0,true)&&!lease.Settle(1200,true)&&inputBlocked(),"Held approval click cannot send input");
        test(!lease.Settle(1300,false),"Release establishes a new quiet period");
        at.Offset(65,90);
        test(!lease.Settle(1630,false)&&!lease.Moved,"Motion after release restarts the handoff");
        test(!lease.Settle(1630+PointerLease.QuietMs-1,false)&&inputBlocked(),"No premature resumption");
        test(lease.Settle(1630+PointerLease.QuietMs,false)&&!lease.Waiting&&!lease.Moved&&!inputBlocked(),"Resume at the new cursor location");
        at.Offset(13,0);test(lease.Moved&&inputBlocked(),"Deliberate movement still stops active control");
        lease.Arm();lease.Think();at.Offset(-75,-200);var motion=lease.Moved;at.Offset(75,200);
        bool stopped=false;try{lease.Act();}catch(InvalidOperationException){stopped=true;}
        test(!motion&&stopped,"Unreviewed action cannot run across manual input during planning");
        lease.Review();lease.Return();lease.Settle(0,false);lease.Suspend();
        test(!lease.Settle(450,false)&&inputBlocked(),"Stop during handoff cannot resurrect a lease");
        lease.Arm();lease.Review();lease.Suspend();
        test(inputBlocked(),"Decline never gives a pending worker control");
    }
    internal static int CheckLaunchers(){
        var args=Environment.GetCommandLineArgs();
        if((args.Length==3||args.Length==4&&args[3]=="--running")&&args[1]=="--catalog"){
            var name=WindowsApps.RequestedName("Open "+args[2]);
            string id=name==args[2]?WindowsApps.InstalledId(name,CancellationToken.None):null;
            bool active=false;
            if(args.Length==4&&id!=null){
                var target=Computer.GameWindow(name,id,0,true);
                active=target!=null&&Computer.StillOpen(target);
            }
            File.WriteAllText("launcher-check.txt","Unique installed package match: "+(id!=null)+
                (args.Length==4?"\nWindow belongs to matching package: "+active:""));
            return id!=null&&(args.Length==3||active)?0:1;
        }
        var items=Computer.Launchers();
        File.WriteAllLines("launcher-check.txt",items.Select(t=>t.Product+"   ·   verified local launcher "+WindowsApps.ValidLauncher(t)));
        return items.All(WindowsApps.ValidLauncher)?0:1;
    }
    static void XboxChecks(Action<bool,string> test){
        var installed=new Dictionary<string,object>{{"name",Engine.Default},{"model",Engine.Default}};
        test(Engine.IsSkyfallCache(installed),"Only the named local Skyfall preset is eligible for idle cache release");
        installed["model"]="separate";
        test(!Engine.IsSkyfallCache(installed),"Do not evict another preset under an ambiguous name");
        installed["model"]=Engine.Default;installed["remote_host"]="example";
        test(!Engine.IsSkyfallCache(installed)&&!Engine.IsSkyfallCache(null),"Never issue an unload for an unknown or remote model");
        var splash=new Target{App="Example",Title="Example",Handle=(IntPtr)11,Pid=1};
        var main=new Target{App="Example",Title="Example",Handle=(IntPtr)12,Pid=2};
        var watch=new LaunchWatch();
        watch.See(null,0);
        test(!watch.Stable(12000)&&!watch.Closed(12000),"A slow first window isn't a closed app");
        watch.See(splash,12500);watch.See(splash,13500);
        test(!watch.Stable(13500),"A brief startup window doesn't establish a stable launch");
        watch.See(null,14000);
        test(!watch.Closed(20000),"Allow the splash to hand off to a main window");
        watch.See(main,20500);watch.See(main,22000);
        test(!watch.Closed(22000)&&!watch.Stable(22000),"A replacement handle restarts the stability check");
        watch.See(main,24000);
        test(watch.Stable(24000)&&watch.FirstSeen==12500,"A stable main window can be acknowledged while it loads");
        watch.See(null,88000);watch.See(null,96000);
        test(watch.Closed(96000)&&!watch.Stable(96000),"A game that exits late in startup must not stay marked as running");
        test(TaskWindows.LocalRoute("Go to the Xbox app and install Halo Infinite",null)&&TaskWindows.LocalRoute("Open the app Halo Infinite",null),"Literal game requests don't need a model loaded");
        test(!TaskWindows.LocalRoute("Describe the screen",null)&&!TaskWindows.LocalRoute("Compare these two versions",null),"Ordinary screen questions still require a model");
        test(new TaskWindows("Play it","Example").LaunchTitle=="Example"&&new TaskWindows("Play it").LaunchTitle==null&&!new TaskWindows("Install it","Example").Acquire,"A play follow-up may reference the last verified game, never install an unnamed one");
        const string conditional="Install Example 2 from Xbox. If it’s already installed, just open it.";
        test(new TaskWindows(conditional).Acquire&&new TaskWindows(conditional).LaunchTitle=="Example 2","Honor explicit already-installed fallback");
        test(WindowsApps.RequestedName("Please download Example 2 and open it if it's already installed.")=="Example 2","Handle an installed fallback in a direct request");
        test(new TaskWindows("Go to Xbox and install Example 2 but do not play it").LaunchTitle==null,"Never trim a negative clause");
        const string installGame="Install the game Example 2";
        test(new TaskWindows(installGame).LocalName(installGame)=="Example 2"&&new TaskWindows(conditional).LocalName(conditional)==null,"Local package first when the user hasn't named a store");
        Func<string,string> query=goal=>XboxRequest.Literal(new TaskWindows(goal));
        test(query("Open the Xbox app and find Halo Infinite. Show me its game page and stop when you see the Install button. Do not click Install, buy or download anything.")=="Halo Infinite","Extract a literal game without including any follow-up instructions");
        test(query("Go ahead and have Skyfall open the Xbox app and find Halo Infinite.")=="Halo Infinite","Understand a request addressed to Skyfall");
        test(query("Look up Forza Horizon 5 in the Xbox app and stop there.")=="Forza Horizon 5","Title before explicit app");
        test(query("Search Xbox for Sea of Thieves")=="Sea of Thieves"&&query("In the Xbox app, look for Minecraft.")=="Minecraft","Alternate phrasing for the same catalog lookup");
        test(query("Search Xbox.com for Sea of Thieves")==null&&query("Search Xbox Game Bar for Sea of Thieves")==null,"Exclude websites and Game Bar");
        test(query("Please go to Xbox and search for Sea of Thieves and stop at Install")=="Sea of Thieves","Stop clause isn't game text");
        test(query("Open Xbox and install Minecraft")=="Minecraft","Install request preserves the exact game title");
        test(new TaskWindows("Open Xbox and install Minecraft").LaunchTitle=="Minecraft"&&new TaskWindows("Download Minecraft from Xbox").LaunchTitle=="Minecraft","An installed game can open on install or download requests");
        test(new TaskWindows("Please download Calculator").JustOpen&&new TaskWindows("Install Paint").Product=="Paint","Recognize installed Windows launchers before acquiring anything");
        test(new TaskWindows("Open the Xbox app and find Halo Infinite. Stop at Install.").LaunchTitle==null&&new TaskWindows("Find Halo Infinite on Xbox").LaunchTitle==null,"A lookup never starts the game");
        test(new TaskWindows("Go to the Xbox app and install Halo Infinite").LaunchTitle=="Halo Infinite","Route a direct request to the existing Xbox game");
        test(new TaskWindows("Open Halo Infinite on Xbox").LaunchTitle=="Halo Infinite"&&new TaskWindows("Play Halo Infinite","Halo Infinite").LaunchTitle=="Halo Infinite","Direct and follow-up play requests");
        test(new TaskWindows("Don't open Halo Infinite on Xbox").LaunchTitle==null&&new TaskWindows("Download Halo Infinite on Xbox but don't play it").LaunchTitle==null,"A negative or stop clause prevents launch");
        test(WindowsApps.RequestedName("Install Halo Infinite")=="Halo Infinite"&&WindowsApps.RequestedName("Download Example 2 please.")=="Example 2","Local request matches one literal display name");
        test(WindowsApps.RequestedName("Install C:\\Temp\\app.exe")==null&&WindowsApps.RequestedName("Open Example and launch another")==null&&WindowsApps.RequestedName("Open Terminal")==null,"No file, command or chained request");
        test(WindowsApps.PackageEntry("Test.Example_123456789abcd!App")&&!WindowsApps.PackageEntry("Test.Example_123456789abcd!App /file")&&!WindowsApps.PackageEntry("C:\\Temp\\app.exe"),"Only a package entry is eligible");
        var gameWindow=new Target{Handle=(IntPtr)10,Title="Example 2",App="Example2"};
        test(XboxCatalog.IsGameWindow(gameWindow,"Example 2"),"A separate visible game window can confirm launch");
        gameWindow.App="Xbox";test(!XboxCatalog.IsGameWindow(gameWindow,"Example 2"),"A game title inside Xbox cannot confirm launch");
        test(query("Open Xbox and find a game")==null&&query("Do not open Xbox and find Halo")==null&&query("Find Halo Infinite in Xbox Game Bar")==null,"No implicit app, negated launch or different product");
        test(query("Find my friends in Xbox")==null&&query("Open Edge and look for Halo")==null&&query("Open Xbox and search for https://example.com")==null,"No social, web or unrelated target");
        var phrase=new TaskWindows("Bring up Xbox and take me to the game listing for Sea of Thieves");
        test(XboxRequest.Proposed(phrase,"sea of thieves")=="Sea of Thieves"&&XboxRequest.Proposed(phrase,"Halo")==null&&XboxRequest.Proposed(phrase,"Thi")==null,"Only literal whole words from this request can be proposed");
        test(!XboxRequest.Valid("A\nB")&&!XboxRequest.Valid("Hello\tthere")&&!XboxRequest.Valid("Hello\n")&&!XboxRequest.Valid("www.example.com"),"No keystrokes or URLs in a query");
        test(XboxCatalog.SearchField("Edit","Search for games, people, and more",true,false),"Accept the labelled game search");
        test(XboxCatalog.Submit(0,true,true,"Example","Example")&&XboxCatalog.Submit(1,true,true,"Example","Example"),"A single retry requires the same focused search and title");
        test(!XboxCatalog.Submit(1,false,true,"Example","Example")&&!XboxCatalog.Submit(1,true,false,"Example","Example"),"No retry on a closed menu or different field");
        test(!XboxCatalog.Submit(1,true,true,"Example","Exmple")&&!XboxCatalog.Submit(2,true,true,"Example","Example"),"No partial query or third Enter");
        test(!XboxCatalog.SearchField("Edit","Search or add friends",true,false)&&!XboxCatalog.SearchField("Edit",XboxCatalog.Search,true,true)&&!XboxCatalog.SearchField("Button",XboxCatalog.Search,true,false)&&!XboxCatalog.SearchField("Edit",XboxCatalog.Search,false,false),"No guessing a field from the position or name alone");
        string root="https://app.xbox.com/products/123456789ABC/example";
        test(XboxCatalog.ProductId(root)=="123456789ABC"&&XboxCatalog.ProductId(root.Replace("/products/","/install/"))==null,"Read an Xbox product id, reject action links");
        test(XboxCatalog.ProductId(root.Replace("app.xbox.com","app.xbox.com.example.org"))==null&&XboxCatalog.ProductId(root.Replace("https:","http:"))==null&&XboxCatalog.ProductId(root.Replace("app.","test@app."))==null,"No lookalikes or alternate origin");
        test(XboxCatalog.Labels("Owned Halo Infinite Shooter","Halo Infinite")&&XboxCatalog.Labels("Free+\nExample 2\nPuzzle","example 2"),"An owned or free card checks against visible text");
        test(!XboxCatalog.Labels("$19.79 Halo Infinite Bundle","Halo Infinite")&&!XboxCatalog.Labels("Owned Halo Infinite Bundle","Halo Infinite")&&!XboxCatalog.Labels("Owned Halo Infinite (Campaign)","Halo Infinite")&&!XboxCatalog.Labels("Owned Different Title","Halo Infinite"),"Reject paid, bundle, campaign and unrelated cards");
        test(!XboxCatalog.Labels("Free Weekend Shooter","Free Weekend")&&!XboxCatalog.Labels("Owned Example Add-on","Example"),"A title containing Free cannot be its own price label");
        const string title="Example 2";
        var heading=new ControlInfo{Name=title,Role="Text",Box=new System.Drawing.Rectangle(150,115,300,50)};
        var primary=new ControlInfo{Name="Install",Role="Button",Box=new System.Drawing.Rectangle(150,255,105,36)};
        var list=new List<ControlInfo>{heading,primary};
        var install=XboxCatalog.Describe(title,list);
        test(install.Message.Contains("stopped at “Install”")&&install.Header.Contains(primary.Box)&&install.Header.Contains(heading.Box),"Report Install and keep the heading and button clear");
        primary.Name="Install on this PC";
        test(XboxCatalog.Describe(title,list).Message.Contains("stopped at “Install on this PC”"),"A PC-specific Install button is still a stopping point");
        primary.Name="Installing";
        test(!XboxCatalog.Describe(title,list).Message.Contains("stopped at"),"An in-progress status isn't an Install button");
        primary.Name="Play";list.Add(new ControlInfo{Name="You own this",Role="ListItem",Box=new System.Drawing.Rectangle(150,190,130,20)});
        test(XboxCatalog.Describe(title,list).Message.Contains("“You own this” and shows “Play”"),"Report the owned game’s actual Play action");
        var ready=XboxCatalog.Describe(title,list);
        test(ready.Playable(title)&&!ready.Playable("Example")&&!ready.Playable(null)&&!install.Playable(title),"Only the exact requested playable title qualifies");
        var acquire=new TaskWindows("Install Example 2 from Xbox");
        var download=new TaskWindows("Go to the Xbox app and download Example 2");
        var play=new TaskWindows("Launch Example 2 on Xbox");
        test(acquire.Acquire&&download.Acquire&&!play.Acquire&&!new TaskWindows("Find Example 2 on Xbox").Acquire,"Only direct install and download requests grant installation");
        test(!new TaskWindows("Open Xbox and install Example 2 but stop at Install").Acquire&&!new TaskWindows("Don't install Example 2 on Xbox").Acquire,"A limit or negative never authorizes installation");
        test(!install.CanInstall(acquire)&&!ready.CanInstall(acquire),"No Install on missing entitlement or an already playable title");
        foreach(string label in new[]{"Install","Install on PC","Install on this PC","Download"}){
            primary.Name=label;
            var owned=XboxCatalog.Describe(title,list);
            test(owned.CanInstall(acquire)&&owned.CanInstall(download)&&!owned.CanInstall(play)&&!owned.CanInstall(new TaskWindows("Install Example on Xbox")),"Only the exact explicitly requested title permits "+label);
            list[2].Name="Free+";
            var free=XboxCatalog.Describe(title,list);
            test(free.CanInstall(acquire)&&!free.Same(owned),"Free title with a changed label must be verified again");
            list[2].Name="You own this";
        }
        foreach(string label in new[]{"Buy","Join Game Pass","Get","Play with Cloud Gaming","Update","Manage","Installing","Queued","Downloading"}){
            primary.Name=label;
            test(!XboxCatalog.Describe(title,list).CanInstall(acquire),"Install never clicks "+label);
        }
        test(XboxCatalog.Progress("Downloading")&&XboxCatalog.Progress("Queued")&&!XboxCatalog.Progress("Download"),"A button press isn't evidence that the download started");
        foreach(string forbidden in new[]{"Install","Install on this PC","Buy","Download","Get","Join Game Pass","Play with Cloud Gaming","Update","Manage"}){
            primary.Name=forbidden;
            test(!XboxCatalog.Describe(title,list).Playable(title),"Never activate "+forbidden+" as Play");
        }
        primary.Name="Play";
        test(!XboxCatalog.Describe(title,list.Take(2).ToList()).Playable(title),"Unverified ownership stops before Play");
        test(XboxCatalog.Describe("Example",list)==null,"Another edition or a prefix isn't an exact name");
        primary.Name="Remove from Play Later";test(XboxCatalog.Describe(title,list)==null,"Ignore Play Later and other nearby actions");
        primary.Name="Play";primary.Box=new System.Drawing.Rectangle(650,275,105,36);
        test(XboxCatalog.Describe(title,list)==null,"Ignore unrelated Play buttons outside the header");
        primary.Box=new System.Drawing.Rectangle(150,255,105,36);list.Add(primary);
        test(XboxCatalog.Describe(title,list)==null,"Never guess between two possible primary actions");
    }
    static void WindowChecks(Action<bool,string> test){
        XboxChecks(test);
        var launch=new Target{App="Xbox",Product="Xbox",Title="Xbox",Launch=WindowsApps.XboxId};
        var xbox=new Target{App="Xbox",Product="Xbox",Title="Xbox",Handle=(IntPtr)11,Pid=90};
        var wrong=new Target{App="msedge",Product="Microsoft Edge",Handle=(IntPtr)12,Pid=70,Title="Xbox"};
        var files=new Target{App="explorer",Product="File Explorer",Handle=(IntPtr)13,Pid=80,Title="Home"};
        var f=Tests.Card(0);f.Window=xbox;f.Title="Xbox";f.Active=true;
        var apps=new List<Target>{wrong,files,launch};
        var route=new TaskWindows("go to the xbox app and install Halo Infinate");
        route.Narrow(apps,null);
        test(route.Product=="Xbox"&&!route.JustOpen&&route.SingleApp&&apps.Count==1,"Explicit Xbox goal excludes Edge and Explorer");
        test(route.FirstStep(apps,false).Destination==launch&&route.Named(launch,apps),"Auto chooses the exact Xbox launcher");
        test(!route.Named(wrong,apps)&&!route.Named(files,apps),"Window titles cannot impersonate an app");
        test(route.FirstStep(new List<Target>{files,wrong},false).Kind=="ask","If Xbox is unavailable, never pick a substitute");
        apps.Add(xbox);test(route.FirstStep(apps,false).Destination==xbox&&!route.Named(launch,apps),"Reuse one running Xbox window");
        var another=new Target{App="Xbox",Product="Xbox",Title="Xbox",Handle=(IntPtr)14,Pid=91};
        apps.Add(another);test(route.FirstStep(apps,false).Kind=="ask"&&!route.Named(xbox,apps),"Two real windows require a choice");
        route.Narrow(apps,f);test(apps.Count==0,"No speculative switches after reaching the named destination");
        test(WindowsApps.Expected(launch,f)&&WindowsApps.Expected(xbox,f),"Verified launch and foreground binding need no second review");
        f.Active=false;test(!WindowsApps.Expected(launch,f),"No automatic preview from an inactive launch");f.Active=true;
        test(!WindowsApps.Expected(wrong,f),"Reject a different live target");
        test(!WindowsApps.ValidLauncher(new Target{App="Xbox",Product="Xbox",Launch="other"}),"Never execute a model path as a launcher");
        test(new TaskWindows("Xbox app").JustOpen&&new TaskWindows("Xbox app").Product=="Xbox","Handle a short app clarification");
        test(new TaskWindows("Please open Notepad.").Product=="Notepad"&&new TaskWindows("Could you switch to File Explorer?").Product=="File Explorer","Natural direct Windows app selection");
        test(new TaskWindows("Go to the Xbox app and find a game").Product=="Xbox","Follow a direct app with a separate task");
        test(new TaskWindows("How do I open Xbox?").Product==null&&new TaskWindows("Do not open Xbox").Product==null&&new TaskWindows("Type Xbox app into Notes").Product==null,"Questions, negation and literal text grant no direct launch");
        test(new TaskWindows("Open Xbox Game Bar").Product==null&&new TaskWindows("Open Xbox.com").Product==null,"A different product or website must never become the Xbox app");
        test(route.Carry(f,"Xbox app",files)==""&&new TaskWindows("Xbox app").Carry(f,"Xbox app",wrong)=="","No fake carry value from an app name");
        test(new TaskWindows("Copy the heading to Notes").Carry(f,"OCEAN 26",another)=="OCEAN 26","A requested value can still be reviewed");
        test(route.Visit(files)&&route.Visit(wrong)&&!route.Visit(files),"Prevent a loop through unrelated windows");
        route.Progress();test(route.Visit(files),"A real action permits a later return");
        route.Grant(f);test(route.Known(xbox)&&!route.Known(another),"Reuse only this window");
        xbox.ContentPid++;test(!route.Known(xbox),"A changed hosted process invalidates the original grant");xbox.ContentPid--;
        xbox.Title="Changed title";test(!route.Known(xbox),"Review a changed destination title");xbox.Title="Xbox";
        test(!new TaskWindows("Read this").Known(xbox),"New task has no inherited window grant");
        route.Forget();test(!route.Known(xbox),"Remembered grants can be revoked");
        var edit=f.Controls[1];edit.Name="Search games";
        var select=new Step{Kind="click",Control=edit};
        test(ActionPolicy.Routine(select,f),"Auto can select a uniquely labelled Xbox search field");
        f.FocusLabel=edit.Describe();f.Focused="f";f.CanType=true;f.EditableValue="";
        var type=new Step{Kind="type",Text="Blue Lake"};
        test(ActionPolicy.Routine(type,f,"Find Blue Lake"),"Literal requested search in an empty Xbox search field");
        test(!ActionPolicy.Routine(type,f,"Find something"),"Do not invent search values");
        edit.Name="Message";f.FocusLabel=edit.Describe();
        test(!ActionPolicy.Routine(type,f,"Find Blue Lake"),"Search authority cannot type in messages");
        var c=f.Controls[0];var click=new Step{Kind="click",Control=c};
        foreach(string s in new[]{"Install","Buy now","Get","Pay","Subscribe","Delete","Allow","Sign in","Redeem","Send","Checkout"}){
            c.Name=s;test(!ActionPolicy.Routine(click,f,"Open Xbox and install the game"),"Keep separate review for "+s);
        }
        c.Name="Library";test(ActionPolicy.Routine(click,f),"Navigate to Xbox library");
        f.Window=files;f.Title="Home";c.Name="Back";
        test(ActionPolicy.Routine(click,f),"Explorer Back is ordinary navigation");
        c.Name="Open";test(!ActionPolicy.Routine(click,f),"Opening an unknown file still requires review");
        var card=Tests.Card(2);card.Active=true;
        string corrected=Planner.GroundHeading(card,"Report the final heading and number.","Heading COMPLETE 58, final number 42.");
        test(corrected.Contains("58")&&!corrected.Contains("42"),"Never report a neighbouring field number as the heading");
    }
    public static int Policy(){
        const string file="policy-check.txt";
        File.WriteAllText(file,"Auto decision checks. Synthetic controls only.\n");
        int fail=0;
        Action<bool,string> test=(ok,name)=>{if(!ok)fail++;File.AppendAllText(file,(ok?"OK ":"FAIL ")+name+"\n");};
        HandoffChecks(test);
        WindowChecks(test);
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
        test(!ActionPolicy.MaySwitch("Don't open Calculator.",calc,apps),"Negated app names grant no automatic switch");
        test(!ActionPolicy.MaySwitch("How do I open Calculator?",calc,apps),"Asking for instructions grants no automatic switch");
        var panel=Tests.Card(0);panel.Active=true;
        var prev=Tests.Card(1);var next=Tests.Card(1);
        prev.Active=next.Active=true;prev.HotButton=1;
        for(int y=42;y<54;y++)for(int x=48;x<110;x++)prev.Sample[y*160+x]=0x657890;
        var finish=new Step{Kind="click",Control=prev.Controls[0]};
        test(!prev.Same(next)&&prev.SameForControl(next,finish),"A uniform highlight clears on the same named button after approval");
        test(!prev.SameForControl(next,new Step{Kind="click"}),"No hover exception for ungrounded coordinates");
        next.Sample[2400]=0x657890;
        test(!prev.SameForControl(next,finish),"A change outside that button invalidates review");
        next.Sample[2400]=0;next.Captions[0]="Other card";
        test(!prev.SameForControl(next,finish),"A changed caption invalidates the proposed click");
        next.Captions[0]=prev.Captions[0];next.Controls[0].Box.Offset(2,3);
        test(!prev.SameForControl(next,finish),"A shifted button invalidates the proposed click");
        next.Controls[0].Box=prev.Controls[0].Box;prev.HotButton=0;
        test(!prev.SameForControl(next,finish),"Color changes without an observed hover still require review");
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
        if(LaunchLab)return Computer.Launchers().Where(t=>t.Product=="Paint").ToList();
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
