using System;
using System.Linq;
using System.IO;
using System.Threading;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using System.Windows.Controls;
using System.Windows.Input;
using System.Collections.Generic;
using System.Diagnostics;
using System.Text;
using System.Text.RegularExpressions;
using System.Net;
using System.Speech.Recognition;
using System.Speech.Synthesis;
using System.Runtime.InteropServices;
namespace Skyfall {
partial class App {
    bool guideVoice,liveChat,resumeLive;
    bool ConversationReady{
        get{return (mode=="Talk"&&(continuous||liveChat))||(mode=="Guide"&&guideVoice&&shot!=null&&!watchRequested);}
    }
    bool windowsDictation;
    bool UseLocalSpeech{get{return LocalSpeech.Included&&!windowsDictation;}}
    sealed class SpeechTurn {
        internal readonly CancellationTokenSource Cancel=new CancellationTokenSource();
        internal volatile bool Finish;
    }
    SpeechTurn localTurn;
    internal static bool ClearSpeech(bool local,bool computer,float confidence){
        return confidence>=(local?(computer?0.90f:0.85f):(computer?0.65f:0.45f));
    }
    bool SendSpeech(float confidence){
        if(partial!=""||!win.IsActive||!ClearSpeech(UseLocalSpeech,mode=="Screen",confidence))return false;
        return (voiceOn&&ConversationReady)||(mode=="Screen"&&spokenGoals);
    }
    void ToggleGuideVoice(){
        guideVoice=!guideVoice;Quiet();
        if(guideVoice){spoken=true;Speaker();}
        SetStatus(guideVoice?"In Guide, select a window and tap Talk. Each clear voice question shares its current preview with the local model. Esc stops listening.":"Guide will keep dictated questions in the composer.");
    }
    void MeterSample(int sample){
        var bars=Bar<StackPanel>("Meter").Children;
        for(int i=0;i<bars.Count-1;i++)((Border)bars[i]).Height=((Border)bars[i+1]).Height;
        ((Border)bars[bars.Count-1]).Height=4+18*Math.Sqrt(Math.Max(0,Math.Min(100,sample))/100.0);
    }
    void Speaker(){
        B("Speak").Content=Icon(spoken?"\uE767":"\uE74F",spoken?"Read aloud":"Sound off");
        B("Speak").ToolTip="Toggle local Windows text to speech";
    }
    SpeechFlow narration;
    Prompt lastPrompt;
    bool interruptForVoice;
    bool CanInterrupt{get{return mode=="Talk"&&Busy&&!hearing&&pending!=null&&!pending.IsCancellationRequested;}}
    bool StopButton{get{return Busy||(speaking&&string.IsNullOrWhiteSpace(Box("Prompt").Text));}}
    // Push-to-interrupt is explicit. Never open the mic over our own output or
    // start another request from an interrupted Computer or Code action.
    void ToggleLiveChat(){
        if(mode!="Talk"||closing)return;
        if(liveChat){Stop();SetStatus("Voice conversation ended.");return;}
        if(Busy||hearing)return;
        if(!string.IsNullOrWhiteSpace(Box("Prompt").Text)||attachment!=null){
            SetStatus("Send or clear the current draft and attachment before starting a voice conversation.");return;
        }
        if(!online){SetStatus("Reconnect to local Ollama before starting a voice conversation.");return;}
        Quiet();liveChat=true;
        Listen(true);
    }
    void TalkNow(){
        if(CanInterrupt){
            interruptForVoice=true;resumeLive=liveChat;
            pending.Cancel();Quiet();
            return;
        }
        if(speaking&&!Busy){bool again=liveChat;Quiet();liveChat=again;}
        Listen();
    }
    void CancelPlayback(){
        if(narration!=null)narration.Cancel();
        narration=null;lastPrompt=null;
        if(mouth!=null)mouth.SpeakAsyncCancelAll();
        waitingSpeech=speaking=false;
    }
    void Quiet(){
        liveChat=false;
        voiceTurn=false;voiceOn=false;waitingSpeech=false;
        if(localTurn!=null){var previous=localTurn;localTurn=null;hearing=false;previous.Cancel.Cancel();}
        if(ear!=null){var old=ear;ear=null;hearing=false;try{old.RecognizeAsyncCancel();}catch{}old.Dispose();}
        CancelPlayback();SetBusy(Busy);ResumeWake();
    }
    void FinishPlayback(){
        if(!speaking||lastPrompt!=null||narration!=null||Busy||closing)return;
        speaking=false;
        bool next=waitingSpeech&&ConversationReady&&voiceOn&&win.IsActive&&Box("Prompt").Text.Length==0;
        waitingSpeech=false;
        if(next)Listen(true);
        else{voiceOn=liveChat=false;SetBusy(false);ResumeWake();}
    }
    void Say(string s){
        if(!spoken||closing||string.IsNullOrWhiteSpace(s))return;
        try{
            if(mouth==null){
                mouth=new SpeechSynthesizer();
#if TEST
                if(LiveChecks.SimulateSpeech)mouth.SetOutputToWaveStream(LiveChecks.Output);
                else
#endif
                mouth.SetOutputToDefaultAudioDevice();
                if(voiceName!=""&&mouth.GetInstalledVoices().Any(v=>v.Enabled&&v.VoiceInfo.Name==voiceName))mouth.SelectVoice(voiceName);
                mouth.Rate=rate;
                mouth.SpeakCompleted+=(o,e)=>win.Dispatcher.BeginInvoke(new Action(()=>{
                    if(o!=mouth||closing||lastPrompt==null||lastPrompt!=e.Prompt)return;
                    lastPrompt=null;
#if TEST
                    if(LiveChecks.VoiceLab)LiveChecks.VoiceLog("Synthesized bytes so far "+LiveChecks.Output.Length);
                    if(LiveChecks.SpokenLab)File.AppendAllText("auto-speech.txt","Spoken output bytes "+LiveChecks.Output.Length+"\n");
#endif
                    if(e.Cancelled||e.Error!=null){Quiet();return;}
                    FinishPlayback();
                }));
            }
            if(!speaking)SuspendWake();
            speaking=true;
            waitingSpeech=voiceOn&&ConversationReady;
            lastPrompt=mouth.SpeakAsync(Regex.Replace(s,@"\x60{3}[\s\S]*?\x60{3}"," Code in the editor. "));
            if(!Busy)SetBusy(false);
        }catch(Exception){Quiet();SetStatus("Windows could not play the reply. Check the default voice and speakers.");}
    }
    internal static SpeechRecognitionEngine NewRecognizer(){
        var info=SpeechRecognitionEngine.InstalledRecognizers().OrderByDescending(i=>i.Culture.TwoLetterISOLanguageName=="en").FirstOrDefault();
        if(info==null)throw new InvalidOperationException("No installed Windows dictation language.");
        var current=new SpeechRecognitionEngine(info);
        try{
            current.LoadGrammar(new DictationGrammar());
            current.InitialSilenceTimeout=TimeSpan.FromSeconds(9);
            current.EndSilenceTimeoutAmbiguous=TimeSpan.FromMilliseconds(1250);
            return current;
        }catch{current.Dispose();throw;}
    }
    string ListeningText(){
        return voiceOn?"Conversation active · speak, then pause. Esc ends listening.":mode=="Screen"&&spokenGoals&&partial==""?
            "Listening · pause to send the goal. Esc cancels.":"Listening · pause to review your words before sending.";
    }
    async Task Transcript(string words,float confidence){
        if(string.IsNullOrWhiteSpace(words)){Quiet();SetStatus("I didn’t catch that. Tap Talk to retry.");return;}
        string draft=(partial+" "+words).Trim();Box("Prompt").Text=draft;Box("Prompt").CaretIndex=draft.Length;
#if TEST
        if(LiveChecks.VoiceLab)LiveChecks.VoiceLog("Heard "+draft+"   "+confidence.ToString("0.00"));
        if(LiveChecks.SimulateSpeech)File.WriteAllText("auto-speech.txt","Synthetic speech only\nRecognized: "+draft+"\nConfidence: "+confidence.ToString("0.00")+"\n");
#endif
        SetBusy(false);if(win.IsActive)FocusComposer();
        if(SendSpeech(confidence)){
            voiceTurn=true;await Send();
        }else{
            voiceOn=liveChat=false;SetBusy(false);ResumeWake();
            SetStatus(ClearSpeech(UseLocalSpeech,mode=="Screen",confidence)?"Review your words, then send.":"I’m unsure of the transcript. Check it before sending.");
        }
    }
    async void ListenOffline(){
        var current=localTurn=new SpeechTurn();
        var ct=current.Cancel.Token;
        hearing=true;SetBusy(false);
        try{
            if(!LocalSpeech.Ready){
                SetStatus("Preparing offline English. Wait for Listening before you speak…");
                await Task.Run(()=>LocalSpeech.Prepare(ct),ct);
            }
            if(current!=localTurn||closing||ct.IsCancellationRequested)return;
            if(current.Finish){Quiet();SetStatus("Stopped before listening.");return;}
            SetStatus(ListeningText());
            bool quickTurn=mode=="Talk"&&voiceOn;
            var result=await Task.Run(()=>{
                IEnumerable<byte[]> input;
#if TEST
                if(LiveChecks.SimulateSpeech)input=LiveChecks.SyntheticPcm();
                else
#endif
                input=Dictation.Microphone(ct);
                return LocalSpeech.Recognize(input,()=>current.Finish,(words,level)=>{
                    win.Dispatcher.BeginInvoke(new Action(()=>{
                        if(localTurn!=current||closing||!hearing)return;
                        if(barActive)MeterSample(level);
                        if(words.Length>0&&words!=lastState)SetStatus(words);
                    }));
                },ct,quickTurn);
            },ct);
            if(current!=localTurn||closing||ct.IsCancellationRequested)return;
            hearing=false;localTurn=null;
            await Transcript(result.Text,current.Finish?0:result.Confidence);
        }catch(Exception e){
            if(current!=localTurn||closing)return;
            Quiet();SetStatus(e.Message+" Try Settings → Voice & wake → Windows.");
        }finally{current.Cancel.Dispose();}
    }
    void Listen(bool next=false){
#if TEST
        if(LiveChecks.VoiceLab&&LiveChecks.Count>=2){
            Quiet();SetStatus("Voice check ended after two turns. No microphone used.");
            LiveChecks.VoiceLog("Ended   "+thread.turns.Count+" messages");return;
        }
#endif
        if(!next&&(hearing||voiceOn)){
            if(hearing&&!voiceOn){
                if(localTurn!=null)localTurn.Finish=true;
                else if(ear!=null)ear.RecognizeAsyncStop();
            }else{Quiet();SetStatus("Voice stopped.");}
            return;
        }
        if(Busy||closing)return;
        try{
            EndFollow();SuspendWake();CancelPlayback();
            if(ear!=null){ear.Dispose();ear=null;}
            voiceOn=ConversationReady&&string.IsNullOrWhiteSpace(Box("Prompt").Text);
            if(voiceOn){spoken=true;Speaker();}
            partial=Box("Prompt").Text.TrimEnd();
            if(UseLocalSpeech){ListenOffline();return;}
            var current=NewRecognizer();ear=current;
#if TEST
            if(LiveChecks.SimulateSpeech)LiveChecks.SpeechInput(current);
            else
#endif
            current.SetInputToDefaultAudioDevice();
            current.AudioLevelUpdated+=(o,e)=>{
                int level=e.AudioLevel;
                win.Dispatcher.BeginInvoke(new Action(()=>{
                    if(ear==current&&hearing&&barActive&&!closing)MeterSample(level);
                }));
            };
            current.SpeechHypothesized+=(o,e)=>win.Dispatcher.BeginInvoke(new Action(()=>{
                if(hearing&&ear==current)SetStatus(e.Result.Text);
            }));
            current.RecognizeCompleted+=(o,e)=>win.Dispatcher.BeginInvoke(new Action(async()=>{
                if(ear!=current||!hearing||closing)return;
                hearing=false;current.SetInputToNull();
                bool ok=!e.Cancelled&&e.Error==null&&e.Result!=null&&!string.IsNullOrWhiteSpace(e.Result.Text);
                if(!ok){Quiet();SetStatus("I didn’t catch that. Tap Talk to retry.");return;}
                await Transcript(e.Result.Text,e.Result.Confidence);
            }));
            hearing=true;SetBusy(false);
            SetStatus(ListeningText());
            current.RecognizeAsync(RecognizeMode.Single);
        }catch(Exception e){Quiet();SetStatus("Microphone unavailable. "+e.Message);}
    }
    void Stop(){
        interruptForVoice=resumeLive=false;
        StopWake();EndFollow();ClearInk();
        renderId++;if(pending!=null)pending.Cancel();
        if(control!=null)control.Dispose();
        Decide(false);Quiet();
        SetStatus("Stopped. Actions already taken remain in place.");
    }
    void Phase(Target w,string label,bool watchFocus=false){
        if(control!=null)control.Phase(w==null?hwnd:w.Handle,label,watchFocus);
    }
    bool StillInTask(){
        var front=Computer.GetForegroundWindow();
        return front==hwnd||(target!=null&&front==target.Handle);
    }
    void Decide(bool yes){
        var d=decision;decision=null;ClosePreview();
        if(d!=null&&yes&&control!=null){
            // Keep the surface in place while the click is being released. A second
            // click must not land on a different control or the underlying desktop.
            B("Deny").IsEnabled=B("Accept").IsEnabled=false;
            var option=UI<CheckBox>("RememberWindow");
            keepWindow=option.IsVisible&&option.IsChecked==true;option.IsEnabled=false;
            SetStatus("Approved. Let the mouse rest to resume.");
        }else HideReview();
        if(d!=null)d.TrySetResult(yes);
    }
    void HideReview(){
        Show("Review",false);Show("RememberWindow",false);L("ReviewText").Text="";B("Accept").Content="";
        B("Deny").IsEnabled=B("Accept").IsEnabled=true;
    }
    void Front(){
        if(closing)return;
        if(win.WindowState==WindowState.Minimized)win.WindowState=WindowState.Normal;
        win.Activate();win.Topmost=true;win.Topmost=barActive&&pinned&&(!Busy||mode!="Screen");
    }
    int reviewCount,stepCount;
    long reviewTime;
    FastPlan fast;
    readonly TaskWindows rememberedWindows=new TaskWindows("");
    bool keepWindow,leaveAppInFront;
    async Task<bool> Confirm(string text,string label,CancellationToken cancel,bool offerRemember=false){
        cancel.ThrowIfCancellationRequested();
        if(closing)return false;
        var waiting=Stopwatch.StartNew();reviewCount++;
        if(control!=null)control.Review();
        if(barActive)SwitchView(false,true);
        keepWindow=false;
        var keep=UI<CheckBox>("RememberWindow");keep.IsChecked=false;keep.IsEnabled=true;
        Show("RememberWindow",offerRemember);
        Record("Review",text);
        SetStatus(mode=="Code"?"Waiting for your review. Only Save as writes a file.":
            control==null?"Review this step before Skyfall continues.":"Paused. Move the mouse freely or press Ctrl + Enter to approve. Esc stops.");
        Front();var ask=new TaskCompletionSource<bool>(TaskCreationOptions.RunContinuationsAsynchronously);decision=ask;
        L("ReviewText").Text=text;B("Accept").Content=label;Show("Review",true);B("Deny").Focus();
        await Task.WhenAny(ask.Task,Task.Delay(90000,cancel));
        if(ask==decision)Decide(false);
        cancel.ThrowIfCancellationRequested();
        bool approved=await ask.Task;
        keepWindow=approved&&offerRemember&&keepWindow;
        Record("Review",approved?"Approved":"Declined or timed out");
        if(approved&&control!=null){
            try{await control.Resume(cancel);}
            finally{HideReview();}
            cancel.ThrowIfCancellationRequested();
            Phase(null,"Resuming");
        }
        reviewTime+=waiting.ElapsedMilliseconds;
        return approved;
    }
    void OpenApp(){
        if(Busy)return;
        var menu=Menu(B("Idea2"));
        foreach(var app in Computer.Launchers()){
            var item=app;
            Item(menu,item.App,async()=>await Inspect(item));
        }
        menu.Items.Add(new Separator());Item(menu,"Choose a running window…",PickWindow);
        menu.IsOpen=true;
    }
    void PickWindow(){
        if(Busy)return;
        var menu=Menu(barActive?Btn("Pick"):B("Attach"));
        if(!barActive)menu.Placement=System.Windows.Controls.Primitives.PlacementMode.Top;
        foreach(var t in Computer.Windows()){
#if TEST
            if(LiveChecks.Restricted&&t.Pid!=LiveChecks.FixtureId)continue;
#endif
            var app=t;var label=t.ToString();
            Item(menu,label.Substring(0,Math.Min(65,label.Length)),async()=>await Inspect(app));
        }
        if(menu.Items.Count==0)Item(menu,"No eligible windows · open an app first",()=>{});
        if(target!=null)Item(menu,"Release window",ReleaseTarget);
        menu.IsOpen=true;
    }
    void ReleaseTarget(){
        EndFollow();ClearInk();watchRequested=false;shot=null;target=null;L("SourceTitle").Text="No window selected";
        if(voiceOn)Quiet();
        UI<Image>("Snapshot").Source=null;Reply("");Render();SetStatus("");
    }
    async Task Inspect(Target w){
        if(Busy)return;
        EndFollow();ClearInk();if(barActive&&small)Compact(false);Reply("");
        var source=new CancellationTokenSource();pending=source;SetBusy(true);
        SetStatus(w.Launch==null?"Reading the selected window…":"Opening "+w.App+"…");
        try{
            if(w.Launch!=null){
                var launch=w;w=await Task.Run(()=>Computer.Switch(launch,source.Token),source.Token);
                await Task.Delay(640,source.Token);
            }
            var f=await Observe(w,source.Token);source.Token.ThrowIfCancellationRequested();
            Display(f,null);Front();SetStatus(watchRequested?WatchInfo:"Review the preview. Send shares this window with the selected local model.");
        }catch(Exception e){SetStatus(e.Message);}
        finally{pending=null;source.Dispose();SetBusy(false);Footer();Reply(latest);}
    }
    static async Task<Frame> Observe(Target w,CancellationToken token){
        var work=Task.Run(()=>Computer.Capture(w,true),token);
        if(await Task.WhenAny(work,Task.Delay(6500,token))!=work){
            token.ThrowIfCancellationRequested();throw new TimeoutException("The selected app is not responding. Try a different window.");
        }
        return await work;
    }
    void Display(Frame f,Step a){
        ClosePreview();shot=f;target=f.Window;
        L("SourceTitle").Text=f.Title;
        ImageSource img=ImageFrom(new MemoryStream(f.Picture));
        if(a!=null&&new[]{"click","double","right","move","drag","up","down"}.Contains(a.Kind)){
            var drawing=new DrawingGroup();double w=img.Width,h=img.Height;
            using(var g=drawing.Open()){
                g.DrawImage(img,new Rect(0,0,w,h));
                var p=new Point(w*a.X/1000,h*a.Y/1000);
                double r=Math.Max(7,w*0.025);
                g.DrawEllipse(null,new Pen(Brushes.Black,r*.30),p,r,r);
                g.DrawEllipse(null,new Pen(Brushes.Gold,r*.17),p,r,r);
                g.DrawEllipse(Brushes.Gold,new Pen(Brushes.Black,1),p,r*.19,r*.19);
                if(a.Kind=="drag")g.DrawLine(new Pen(Brushes.Gold,3),p,new Point(w*a.EndX/1000,h*a.EndY/1000));
            }
            img=new DrawingImage(drawing);
        }
        UI<Image>("Snapshot").Source=img;Show("SnapHint",false);Render();Reply(latest);
    }
    async Task<string> UseComputer(string goal,List<Turn> history,CancellationToken token){
        reviewCount=stepCount=0;reviewTime=0;leaveAppInFront=false;
#if TEST
        var timing=Stopwatch.StartNew();
#endif
        fast=Auto&&!detailed?new FastPlan():null;
        if(!TaskWindows.LocalRoute(goal,lastXboxGame))await Task.Run(()=>Engine.Check(Engine.Model,true),token);
        token.ThrowIfCancellationRequested();
        if(Computer.GetForegroundWindow()!=hwnd)return "Skyfall lost focus before starting. Send your goal again when ready.";
        control=new DesktopGlow(win,hwnd,hotkey?stopChord:"Esc in Skyfall",Stop);
        control.Begin();
        await System.Windows.Threading.Dispatcher.Yield(System.Windows.Threading.DispatcherPriority.Background);
#if TEST
        if(LiveChecks.Interrupt){
            Phase(null,"Interruption check",true);
            SetStatus("Interrupt now · no mouse or keyboard actions will be sent.");
            await Task.Delay(45000,token);return "Test timed out.";
        }
#endif
        var access=new TaskWindows(goal,lastXboxGame);
        lastXboxGame=null;
        string localName=access.LocalName(goal);
#if TEST
        if(LiveChecks.Restricted)localName=null;
#endif
        if(localName!=null){
            AppStep(null,"Checking this PC",localName,true);
            var id=await XboxStage(ct=>WindowsApps.InstalledId(localName,ct),12000,token);
            if(id!=null)return await OpenInstalled(localName,id,token);
            if(access.Product==null&&Regex.IsMatch(goal,@"\b(?:install|download)\b",RegexOptions.IgnoreCase))
                return "I couldn't verify an installed app named “"+localName+"”. For a game, try “Install "+localName+" from Xbox”. Otherwise specify its source.";
            if(access.Product==null&&!online)return "I couldn't match a Windows package. Connect Ollama to plan another way to open it.";
        }
        if(access.Product=="Xbox"){
            var game=await XboxRequest.Resolve(access,token);
            token.ThrowIfCancellationRequested();
            if(game!=null||access.JustOpen)return await XboxTask(access,game,token);
            if(XboxRequest.CanExtract(access))return "Which game should I find? Include its exact title and the Xbox app in your request.";
        }
        var moves=new List<string>();Frame f=shot;
        // An explicit new destination supersedes an old preview. Do not focus,
        // capture or send a stale Explorer/browser window to decide how to open Xbox.
        if(access.Product!=null&&!access.AlreadyThere(f))f=null;
        var last="-";int repeats=0;string carried=null;bool transferred=false;
        int maxSteps=stepLimit;string verifiedText=null;
        for(int i=0;i<maxSteps;i++){
            token.ThrowIfCancellationRequested();
            if(f!=null&&i==0){
                // Compare like with like. An approved window gains a focus ring on activation.
                // Later iterations already have the frame captured immediately after the last step.
                if(access.JustOpen&&access.AlreadyThere(f)){
                    Phase(f.Window,"Opening "+access.Product);
                    await Task.Run(()=>Computer.Focus(f.Window,token),token);
                    token.ThrowIfCancellationRequested();
                    leaveAppInFront=true;stepCount++;AddBubble("action","1. Switch to "+access.Product);
                    return access.Product+" is open.";
                }
                Phase(f.Window,"Checking "+f.Window.App);
                if(f.Active||Auto)await Task.Run(()=>Computer.Focus(f.Window,token),token);
                var next=await Observe(f.Window,token);token.ThrowIfCancellationRequested();
                if(!f.SameForControl(next)){
                    Display(next,null);
                    if(!await Confirm("The preview changed. Use the updated window for this task?","Use window",token))return "Stopped before sharing the changed window.";
                    if(Auto)await Task.Run(()=>Computer.Focus(f.Window,token),token);
                }
                f=next;access.Grant(f);Display(f,null);
            }
            token.ThrowIfCancellationRequested();
            string state="Step "+(i+1)+"   ·   "+(f==null?"Choosing an app":"Checking "+f.Window.App);
            SetStatus(state+"…");
            var foreground=Computer.GetForegroundWindow();
            if(foreground!=hwnd&&(f==null||foreground!=f.Window.Handle))return "You switched windows. Skyfall stopped.";
            control.Phase(foreground,state,true,true);
#if TEST
            if(LiveChecks.ReachLab&&i==0){
                // Expose the production planning interval long enough to move
                // the pointer before a decision arrives, with no input generated.
                SetStatus("Move over the disposable card before the next step.");
                for(int tick=0;tick<450&&!control.Pointer.ReviewNeeded;tick++)await Task.Delay(100,token);
                if(!control.Pointer.ReviewNeeded)return "No movement observed. Test stopped without input.";
                File.AppendAllText("indicator-check.txt","Motion before planner result, action must wait for review\n");
            }
#endif
            if(verifiedText!=null){
                if(!await Planner.NeedsMoreAfterEntry(goal,verifiedText,token))
                    return "I entered the text and verified it.";
                verifiedText=null;
            }
            var catalog=Computer.Catalog(f==null?null:f.Window);
            if(Auto&&(catalog.Any(x=>x.Launch==null&&ActionPolicy.Calculator(x))||(f!=null&&ActionPolicy.Calculator(f.Window))))
                catalog.RemoveAll(x=>x.Launch!=null&&ActionPolicy.Calculator(x));
            access.Narrow(catalog,f);
            var a=f==null&&i==0?access.FirstStep(catalog,fast!=null&&history.Count==0):null;
            if(a==null)a=fast==null?await Planner.Next(f,WithNotes(goal),moves,catalog,history,token,carried):
                await fast.Next(f,WithNotes(goal),moves,catalog,history,token,carried);
#if TEST
            if(LiveChecks.Restricted&&fast!=null&&f!=null&&(f.Window.IsCalculator||f.Window.Pid==LiveChecks.FixtureId))
                File.AppendAllText("indicator-check.txt",timing.ElapsedMilliseconds+" ms · Step "+(i+1)+" "+a.Kind+" · "+fast.ModelMs+" ms cumulative · "+
                    (f.Window.IsCalculator?"Calculator · recognized display "+(f.Readout!=null)+" · batches "+fast.Batches:
                    "lab · simple "+ActionPolicy.HasLabels(f)+" · partial "+f.PartialTree+" · "+f.Captions.Count+" captions")+"\n");
#endif
            token.ThrowIfCancellationRequested();
            if(Auto){
                var fg=Computer.GetForegroundWindow();
                if(fg!=hwnd&&(f==null||fg!=f.Window.Handle))
                    return "You switched windows. I paused before sending more input.";
            }
            if(a.Kind=="ask"||a.Kind=="done"){
                if(string.IsNullOrWhiteSpace(a.Reason))return "Please review the window.";
                return a.Kind=="done"?Planner.GroundHeading(f,goal,a.Reason):a.Reason;
            }
            string description=a.Description();
            if(description==last){if(++repeats>=2&&!ActionPolicy.CalculatorKey(f,a.Control)) return "The same step was proposed again. I stopped to prevent a loop.";}else repeats=0;
            last=description;
            if(a.Kind=="switch"){
                if(!access.Visit(a.Destination))return "I stopped before switching back again without making progress. Select the window you want to use.";
                var carry=access.Carry(f,a.Text,a.Destination);
                if(carry.Length>500||carry.Any(char.IsControl))return "The value to carry between windows is too long or contains line breaks. Try a shorter selection.";
                var remember=carry.Length==0?"":"\nKeep this value for the task · “"+carry+"”";
                bool number=fast!=null&&carry.Length>0&&fast.VerifiedNumber(f,a.Destination,carry,goal);
                bool direct=Auto&&!control.Pointer.ReviewNeeded&&(number||carry.Length==0&&(access.Named(a.Destination,catalog)||access.Known(a.Destination)||
                    rememberedWindows.Known(a.Destination)||(a.Destination.Product=="Calculator"&&ActionPolicy.MaySwitch(goal,a.Destination,catalog))));
                if(!direct&&!await Confirm(a.Destination.ToString()+remember+(Auto?
                    "\nUse this window with the local model for routine steps in this task?":
                    "\nOpen this window and use its preview with the local model?"),Auto?"Allow window":"Continue",token,Auto&&!access.JustOpen&&carry.Length==0))
                    return "Stopped before switching apps.";
                bool saveWindow=!direct&&keepWindow;
                if(a.Destination.Launch==null&&a.Destination.Handle==IntPtr.Zero)return "This window is unavailable.";
                Phase(a.Destination,"Opening "+a.Destination.App);
                var w=await Task.Run(()=>Computer.Switch(a.Destination,token,direct&&f!=null?f.Window:null),token);
                token.ThrowIfCancellationRequested();
                control.Phase(w.Handle,"Reading "+w.App,true,true);
                if(access.JustOpen&&w.Product==access.Product&&Computer.GetForegroundWindow()==w.Handle){
                    leaveAppInFront=true;stepCount++;AddBubble("action",(i+1)+". "+description);
                    if(f==null&&shot!=null)ReleaseTarget();
                    return access.Product+" is open.";
                }
                await Task.Delay(w.ContentHandle==IntPtr.Zero?230:360,token);
                var fresh=await Observe(w,token);token.ThrowIfCancellationRequested();Display(fresh,null);
                bool known=WindowsApps.Expected(a.Destination,fresh);
                if(!known){
                    if(!await Confirm("The window changed while opening. Use the updated preview with the local model?","Use preview",token))return "Stopped before sharing the new window.";
                    if(Auto)await Task.Run(()=>Computer.Focus(w,token),token);
                }
                access.Grant(fresh);
                if(known&&saveWindow)rememberedWindows.Grant(fresh);
                carried=carry;transferred=false;
                if(carry.Length!=0)description+=" · Value from previous window "+Engine.Stringify(carry);
                f=fresh;
            }else if(a.Kind=="wait"){
                await Task.Delay(1100,token);
                if(f!=null){f=await Observe(f.Window,token);token.ThrowIfCancellationRequested();Display(f,null);}
            }else{
                if(f==null)throw new Exception("Select a window first.");
                Display(f,a);
                bool automatic=Auto&&!control.Pointer.ReviewNeeded&&ActionPolicy.Routine(a,f,goal,carried);
                if(!automatic&&!await Confirm(f.Window.App+"  ·  "+description+(string.IsNullOrWhiteSpace(a.Reason)?"":"\n"+a.Reason),"Approve step",token))
                    return "Stopped before "+description+".";
                SetStatus("Applying "+description);
                Phase(f.Window,"Step "+(i+1)+"   ·   Using "+f.Window.App);
                bool stale=false;
                try{await Task.Run(()=>Computer.Perform(f,a,token,automatic,control.Pointer),token);}
                catch(StaleFrameException){stale=true;}
                if(stale){
                    if(fast!=null)fast.Clear();
                    f=await Observe(f.Window,token);token.ThrowIfCancellationRequested();Display(f,null);
                    if(!await Confirm("The window changed before input. Nothing was sent. Recheck this new preview?","Recheck",token))return "Stopped before "+description+".";
                    if(Auto)await Task.Run(()=>Computer.Focus(f.Window,token),token);
                    continue;
                }
#if TEST
                if(LiveChecks.Restricted)File.AppendAllText("indicator-check.txt",timing.ElapsedMilliseconds+" ms · input checked and sent\n");
#endif
                await Task.Delay(InputDelay(automatic),token);
                if(Computer.GetForegroundWindow()!=f.Window.Handle){
                    var front=Computer.GetForegroundWindow();
                    var child=Computer.Windows().FirstOrDefault(x=>x.Handle==front&&
                        (x.ContentPid==0?x.Pid:x.ContentPid)==(f.Window.ContentPid==0?f.Window.Pid:f.Window.ContentPid));
                    if(child==null)return description+" was sent. A different window came forward. Choose it to continue.";
                    AddBubble("action",(i+1)+". "+description);
                    bool knownChild=Auto&&(access.Known(child)||rememberedWindows.Known(child));
                    if(!knownChild&&!await Confirm(child.ToString()+"\nInclude this new window and its local model preview in this task?","Allow window",token,Auto))return "Paused before reading the new window.";
                    bool saveChild=!knownChild&&keepWindow;
                    var frame=await Observe(child,token);token.ThrowIfCancellationRequested();Display(frame,null);
                    if(frame.Title!=child.Title){
                        saveChild=false;
                        if(!await Confirm("The new window changed. Use its updated preview?","Use preview",token))return "Paused before sharing.";
                    }
                    access.Grant(frame);if(saveChild)rememberedWindows.Grant(frame);
                    access.Progress();
                    if(fast!=null)fast.Clear();
                    if(Auto)await Task.Run(()=>Computer.Focus(child,token),token);
                    f=frame;moves.Add(description);moves.Add("Changed window to "+f.Title);
                    continue;
                }
                control.Phase(f.Window.Handle,"Checking result",true,true);
                var after=await Observe(f.Window,token);
                if(automatic&&!f.ChangedAfter(after)&&a.Kind!="key"){
                    await Task.Delay(380,token);
                    after=await Observe(f.Window,token);
                }
                token.ThrowIfCancellationRequested();Display(after,null);
                if(fast!=null&&fast.ExpectsResult&&!fast.CheckResult(after)){
                    await Task.Delay(350,token);after=await Observe(f.Window,token);Display(after,null);
                    if(!fast.CheckResult(after))return "The calculator display didn’t match the planned step. I stopped before continuing.";
                }
                if(!VerifiedEntry(f,after,a,automatic,carried))
                    return "I couldn't verify the same field and its new value. I stopped before making any more changes.";
                if(!f.ChangedAfter(after)&&a.Kind!="move"&&a.Kind!="key"){
                    AddBubble("action",description);
                    return "I sent that input but couldn't verify a visible change. Please check the result.";
                }
                if((a.Kind=="type"||a.Kind=="replace")&&f.Focused!=null&&after.Focused==f.Focused&&after.Active&&
                    after.EditableValue==a.Text&&(fast==null||!fast.VerifyingField))verifiedText=a.Text;
                f=after;
                access.Grant(after);access.Progress();
                if(a.Kind=="click"&&transferred){carried=null;transferred=false;}
                if((a.Kind=="type"||a.Kind=="replace")&&!string.IsNullOrEmpty(carried))transferred=true;
            }
            stepCount++;moves.Add(description);AddBubble("action",(i+1)+". "+description);Scroll();
        }
        return "I reached the "+maxSteps+"-step limit. Review the current window before continuing.";
    }
    internal static bool VerifiedEntry(Frame before,Frame after,Step action,bool automatic,string carried){
        if(action.Kind!="replace"&&!(action.Kind=="type"&&(automatic||!string.IsNullOrEmpty(carried))))return true;
        return before.Focused!=null&&after.Active&&after.Window.Handle==before.Window.Handle&&
               after.Focused==before.Focused&&after.EditableValue==action.Text;
    }
    internal static string FileContent(string text){
        if(Regex.Matches(text,@"(?m)^[ \t]*\x60{3}").Count!=2)return null;
        var match=Regex.Match(text,@"(?:^|\n)[ \t]*\x60{3}[^\r\n]*\r?\n([\s\S]*?)\r?\n[ \t]*\x60{3}[ \t]*(?:\r?\n|$)");
        return match.Success?match.Groups[1].Value:null;
    }
    async Task Send(){
        string prompt=Box("Prompt").Text.Trim();
        if(Busy||hearing||prompt.Length==0)return;
        if(mode=="Guide"&&shot==null){SetStatus("Choose a window for Guide first.");ResumeWake();return;}
        if(!online&&!(mode=="Screen"&&TaskWindows.LocalRoute(prompt,lastXboxGame))){
            int generation=renderId;var previous=thread;
            await Connect();if(!online||Busy||closing||hearing||generation!=renderId||thread!=previous||Box("Prompt").Text.Trim()!=prompt){ResumeWake();return;}
        }
        if(prompt.Length>6000){SetStatus("Please shorten your message to 6,000 characters.");return;}
        if(mode=="Code"&&Box("Editor").Text.Length+ReferenceSize()>14500){SetStatus("Select less code. The combined limit is 14,500 characters.");return;}
        launchWatch=null;
        EndFollow();ClearInk();Reply("");
        bool fromBar=barActive;
        if(barActive&&pane!="Log")OpenPane("");
        if(!voiceTurn)Quiet();voiceTurn=false;
        ResumeWake();
        var history=thread.turns.ToList();
        var watch=Stopwatch.StartNew();
        int run=++renderId;
        var source=new CancellationTokenSource();var token=source.Token;
        source.CancelAfter(TimeSpan.FromMinutes(mode=="Screen"?9:3));pending=source;
        Remember(prompt);
        var user=new Turn("user",prompt);
        thread.turns.Add(user);sessions.Remove(thread);sessions.Insert(0,thread);Recents();
        Box("Prompt").Clear();Render();
        AddBubble("user",prompt);
        TextBox answer=null;double first=0;string summary=null;
        var stream=narration=mode=="Talk"&&spoken?new SpeechFlow(Say):null;
        Action<string> progress=s=>{
            win.Dispatcher.BeginInvoke(new Action(()=>{
                if(run!=renderId||!Busy||token.IsCancellationRequested||closing||decision!=null||summary!=null)return;
                if(answer==null){first=watch.Elapsed.TotalSeconds;answer=AddBubble("assistant","");}
                if(stream!=null)stream.Push(s);
                answer.Text=s;Scroll();if(barActive)Reply(s);SetStatus(speaking?"Speaking…":"Writing…");
            }));
        };
        try {
            string reply;
            SetStatus("Thinking locally…");
            if(mode=="Screen") {
                reply=await UseComputer(prompt,history,token);
                token.ThrowIfCancellationRequested();
                if(control!=null)control.Dispose();
                if(!leaveAppInFront&&StillInTask())Front();
            } else if(mode=="Guide"){
                reply=watchRequested?await Watch(WithNotes(prompt),token):await Guide(WithNotes(prompt),history,token);
            } else if(mode=="Code"){
                string code=Box("Editor").Text;
                if(codingWithOC)SetStatus("OpenCode is working with the local model…");
                reply=await ProposeCode(code,prompt,history,progress,token);
                token.ThrowIfCancellationRequested();
                string file=CodeProposal(code,reply);
                if(file!=null){
                    summary=CodeSummary(reply);
                    if(answer==null)answer=AddBubble("assistant",summary);else answer.Text=summary;
                    if(await ReviewCode(code,file,token)){
                        Box("Editor").SelectAll();Box("Editor").SelectedText=file;Box("Editor").Select(0,0);Box("Editor").ScrollToHome();
                    }
                }
            } else {
                var image=attachment==null?null:Convert.ToBase64String(attachment);
                reply=await Engine.Ask(instructions,history,WithNotes(prompt),image,null,progress,token);
                attachment=null;
            }
            token.ThrowIfCancellationRequested();
            renderId++;
            if(answer==null)answer=AddBubble("assistant",reply);else answer.Text=summary??reply;
            thread.turns.Add(new Turn("assistant",reply));
#if TEST
            if(LiveChecks.VoiceLab)LiveChecks.VoiceLog("Reply "+reply);
            if(LiveChecks.SpokenLab)File.AppendAllText("auto-speech.txt","Reply "+reply+"\n");
#endif
            Reply(reply);Record("Skyfall",reply);
            string elapsed=watch.Elapsed.TotalSeconds.ToString("0.0")+" s total";
            if(mode=="Screen"){
                string count=stepCount+(stepCount==1?" step":" steps")+"   ·   "+reviewCount+(reviewCount==1?" review":" reviews");
                SetStatus(count+"   ·   "+elapsed+(reviewCount>0?"   ·   "+(reviewTime/1000.0).ToString("0.0")+" s waiting for review":""));
#if TEST
                if(LiveChecks.Restricted){
                    if(LiveChecks.SimulateSpeech)File.AppendAllText("auto-speech.txt",L("Status").Text+"\n");
                    else File.WriteAllText("auto-desktop.txt",L("Status").Text+"\n"+(fast==null?"Review":("Auto decisions "+fast.Decisions+", batches "+fast.Batches+", model time "+fast.ModelMs+" ms"))+"\n");
                }
#endif
            }else SetStatus((first>0?"First text "+first.ToString("0.0")+" s   ·   ":"")+elapsed);
            Scroll();
            if(stream!=null){stream.Push(reply,true);narration=null;}
            else if(mode!="Talk")Say(summary??reply);
        }catch(Exception e){
            renderId++;Quiet();
            if(control!=null)control.Dispose();
            if(mode!="Screen"&&!token.IsCancellationRequested&&win.IsActive)Front();
            var reason=interruptForVoice?"Reply interrupted.":
                control!=null&&control.Yielded?control.StopReason:
                token.IsCancellationRequested&&mode=="Talk"?"Reply stopped.":
                token.IsCancellationRequested?"Stopped or timed out. Check the last action.":e.Message;
            AddBubble("action",reason);Reply(reason);SetStatus("Ready to retry.");thread.turns.Add(new Turn("assistant","[Stopped without completing the request]"));
        }finally{
            if(control!=null){control.Dispose();control=null;}
            Decide(false);pending=null;source.Dispose();watchRequested=false;Render();
            if(!closing&&fromBar&&!barActive&&mode!="Code"){rememberShape=false;SwitchView(true,true);}
            if(!closing&&win.IsActive)FocusComposer();
            FinishPlayback();
            if(interruptForVoice){
                interruptForVoice=false;
                if(!closing&&win.IsActive&&mode=="Talk"&&Box("Prompt").Text.Length==0){
                    liveChat=resumeLive;Listen(true);
                }
                resumeLive=false;
            }
            if(!closing)ResumeWake();
#if TEST
            if(LiveChecks.Interrupt&&!closing)Box("Prompt").Text="Test interruption without sending input to another app.";
#endif
        }
    }
#if TEST
    internal int Layout(){
        hotkey=true;grabShortcut=true;Footer();online=Engine.Models().Contains(Engine.Model);
        B("ChooseModel").Content=ShortModel(Engine.Model)+"   ⌄";
        L("Service").Text=online?"Local Ollama online":"Check Ollama";
        UI<System.Windows.Shapes.Ellipse>("Light").Fill=ColorOf(online?"#6ADBB4":"#FFD767");
        var root=(FrameworkElement)win.Content;
        Action<string,int,int> render=(file,width,height)=>{
            root.Measure(new Size(width,height));root.Arrange(new Rect(0,0,width,height));root.UpdateLayout();
            var bm=new RenderTargetBitmap(width,height,96,96,PixelFormats.Pbgra32);bm.Render(root);
            var enc=new PngBitmapEncoder();enc.Frames.Add(BitmapFrame.Create(bm));
            using(var dest=File.Create(file+".png"))enc.Save(dest);
        };
        render("Home",1144,754);
        render("HomeCompact",824,552);
        render("HomeWide",1360,552);
        New("Talk");render("Chat",1144,754);
        New("Code");render("Code",1144,754);
        render("CodeCompact",824,552);
        Box("Editor").Text=cert="def price(n):\r\n    return n\r\n";L("FileLabel").Text="checkout.py";
        references.Add("rates.py","UNIT_PRICE = 17\n");UpdateSources();
        string request="Use the price from rates.py to calculate the total.";
        thread.turns.Add(new Turn("user",request));Render();AddBubble("user",request);
        AddBubble("assistant","Each unit now uses UNIT_PRICE from rates.py.");
        CodeReviewCard(cert,"from rates import UNIT_PRICE\r\n\r\ndef price(n):\r\n    return n * UNIT_PRICE\r\n");
        SetStatus("Waiting for your review. Only Save as writes a file.");
        SetBusy(true);Show("Review",true);L("ReviewText").Text="Apply the proposal to the editor? You can undo it before saving.";
        B("Accept").Content="Use code";render("CodeReview",1144,754);
        Show("Review",false);SetBusy(false);
        New("Screen");
        pending=new CancellationTokenSource();
        var card=Tests.Card(1);
        var action=Step.Decode("{\"action\":\"click\",\"id\":1}",card,new List<Target>());
        string goal="Please complete this card for me and tell me the final heading and number when it's done.";
        thread.turns.Add(new Turn("user",goal));sessions.Add(thread);Recents();
        AddBubble("user",goal);AddBubble("action","1. Click “Next”");Display(card,null);
        SetStatus("Step 2   ·   Checking Skyfall Lab…");SetBusy(true);render("Active",1144,754);
        Display(card,action);
        SetStatus("Paused. Move the mouse freely or press Ctrl + Enter to approve. Esc stops.");
        SetBusy(true);Show("Review",true);L("ReviewText").Text="SkyfallLab  ·  "+action.Description()+"\nClick Finish to complete the card and reveal the final heading and number.";B("Accept").Content="Approve step";
        render("Review",1144,754);render("Small",824,552);
        foreach(bool review in new[]{false,true}){
            var art=DesktopGlow.Preview(review);
            var surface=new Grid{Width=1192,Height=826,Background=ColorOf("#182345")};
            surface.Children.Add(new Border{Margin=new Thickness(23,47,23,23),BorderThickness=new Thickness(1),
                BorderBrush=ColorOf("#465078"),Child=new Image{Source=ImageFrom(File.OpenRead(review?"Review.png":"Active.png")),Stretch=Stretch.None}});
            surface.Children.Add(art);
            surface.Measure(new Size(1192,826));surface.Arrange(new Rect(0,0,1192,826));surface.UpdateLayout();
            var bitmap=new RenderTargetBitmap(1192,826,96,96,PixelFormats.Pbgra32);bitmap.Render(surface);
            var image=new PngBitmapEncoder();image.Frames.Add(BitmapFrame.Create(bitmap));
            using(var dest=File.Create(review?"GlowReview.png":"Glow.png"))image.Save(dest);
        }
        pending.Dispose();pending=null;
        BarLayouts(render);
        return online?0:1;
    }
    void Preview(){
        win.Dispatcher.InvokeAsync(async()=>{
            await Task.Delay(1500);
            var root=(FrameworkElement)win.Content;
            var b=new RenderTargetBitmap((int)root.ActualWidth,(int)root.ActualHeight,96,96,PixelFormats.Pbgra32);
            b.Render(root);
            var enc=new PngBitmapEncoder();enc.Frames.Add(BitmapFrame.Create(b));
            using(var file=File.Create("preview.png"))enc.Save(file);
            win.Close();
        });
    }
#endif
}
static class RecentExt {
    public static IEnumerable<Turn> TakeLastSafe(this List<Turn> t,int n){return t.Skip(Math.Max(0,t.Count-n));}
}
}
