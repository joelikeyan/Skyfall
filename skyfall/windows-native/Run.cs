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
    void Speaker(){
        B("Speak").Content=Icon(spoken?"\uE767":"\uE74F",spoken?"Read aloud":"Sound off");
        B("Speak").ToolTip="Toggle local Windows text to speech";
    }
    void Quiet(){
        voiceTurn=false;voiceOn=false;waitingSpeech=false;
        if(hearing&&ear!=null){hearing=false;ear.RecognizeAsyncCancel();}
        if(mouth!=null)mouth.SpeakAsyncCancelAll();
        SetBusy(Busy);
    }
    void Say(string s){
        if(!spoken||closing||string.IsNullOrWhiteSpace(s))return;
        try{
            if(mouth==null){
                mouth=new SpeechSynthesizer();mouth.SetOutputToDefaultAudioDevice();
                mouth.SpeakCompleted+=(o,e)=>win.Dispatcher.BeginInvoke(new Action(()=>{
                    if(!e.Cancelled&&waitingSpeech&&continuous&&mode=="Talk"&&voiceOn&&!closing&&!Busy&&win.IsActive){
                        waitingSpeech=false;Listen(true);
                    }
                }));
            }
            waitingSpeech=voiceOn && continuous;
            mouth.SpeakAsync(Regex.Replace(s,@"\x60{3}[\s\S]*?\x60{3}"," Code in the editor. "));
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
    void Listen(bool next=false){
        if(!next&&(hearing||voiceOn)){
            if(hearing&&!voiceOn)ear.RecognizeAsyncStop();else{Quiet();SetStatus("Voice stopped.");}
            return;
        }
        if(Busy||closing)return;
        try{
            if(mouth!=null)mouth.SpeakAsyncCancelAll();
            if(ear!=null){ear.Dispose();ear=null;}
            var current=NewRecognizer();ear=current;
#if TEST
            if(LiveChecks.SimulateSpeech)LiveChecks.SpeechInput(current);
            else
#endif
            current.SetInputToDefaultAudioDevice();
            voiceOn=continuous&&mode=="Talk"&&string.IsNullOrWhiteSpace(Box("Prompt").Text);
            if(voiceOn){spoken=true;Speaker();}
            partial=Box("Prompt").Text.TrimEnd();
            current.SpeechHypothesized+=(o,e)=>win.Dispatcher.BeginInvoke(new Action(()=>{
                if(hearing&&ear==current)SetStatus(e.Result.Text);
            }));
            current.RecognizeCompleted+=(o,e)=>win.Dispatcher.BeginInvoke(new Action(async()=>{
                if(ear!=current||!hearing||closing)return;
                hearing=false;current.SetInputToNull();
                bool ok=!e.Cancelled&&e.Error==null&&e.Result!=null&&!string.IsNullOrWhiteSpace(e.Result.Text);
                if(!ok){Quiet();SetStatus("I didn’t catch that. Tap Talk to retry.");return;}
                string draft=(partial+" "+e.Result.Text).Trim();Box("Prompt").Text=draft;Box("Prompt").CaretIndex=draft.Length;
#if TEST
                if(LiveChecks.SimulateSpeech)File.WriteAllText("auto-speech.txt","Synthetic WAV input only\nRecognized: "+draft+"\nConfidence: "+e.Result.Confidence.ToString("0.00")+"\n");
#endif
                SetBusy(false);Box("Prompt").Focus();
                if(((voiceOn&&e.Result.Confidence>=0.45f)||(mode=="Screen"&&spokenGoals&&partial==""&&e.Result.Confidence>=0.65f))&&win.IsActive){
                    voiceTurn=true;await Send();
                }else{voiceOn=false;SetBusy(false);SetStatus("Review your words, then send.");}
            }));
            hearing=true;SetBusy(false);
            SetStatus(voiceOn?"Conversation active · speak, then pause. Esc ends listening.":mode=="Screen"&&spokenGoals&&partial==""?"Listening · pause to send the goal. Esc cancels.":"Listening · pause to review your words before sending.");
            current.RecognizeAsync(RecognizeMode.Single);
        }catch(Exception e){Quiet();SetStatus("Microphone unavailable. "+e.Message);}
    }
    void Stop(){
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
        var d=decision;decision=null;ClosePreview();Show("Review",false);
        L("ReviewText").Text="";B("Accept").Content="";
        if(d!=null)d.TrySetResult(yes);
    }
    void Front(){
        if(closing)return;
        if(win.WindowState==WindowState.Minimized)win.WindowState=WindowState.Normal;
        win.Activate();win.Topmost=true;win.Topmost=false;
    }
    int reviewCount,stepCount;
    long reviewTime;
    FastPlan fast;
    async Task<bool> Confirm(string text,string label,CancellationToken cancel){
        cancel.ThrowIfCancellationRequested();
        if(closing)return false;
        var waiting=Stopwatch.StartNew();reviewCount++;
        if(control!=null)control.Review();
        Front();var ask=new TaskCompletionSource<bool>(TaskCreationOptions.RunContinuationsAsynchronously);decision=ask;
        L("ReviewText").Text=text;B("Accept").Content=label;Show("Review",true);B("Deny").Focus();
        await Task.WhenAny(ask.Task,Task.Delay(90000,cancel));
        if(ask==decision)Decide(false);
        reviewTime+=waiting.ElapsedMilliseconds;
        cancel.ThrowIfCancellationRequested();
        bool approved=await ask.Task;
        if(approved)Phase(null,"Resuming");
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
        var menu=Menu(B("Attach"));menu.Placement=System.Windows.Controls.Primitives.PlacementMode.Top;
        foreach(var t in Computer.Windows()){
            var app=t;var label=t.ToString();
            Item(menu,label.Substring(0,Math.Min(65,label.Length)),async()=>await Inspect(app));
        }
        if(menu.Items.Count==0)Item(menu,"No eligible windows · open an app first",()=>{});
        if(target!=null)Item(menu,"Release window",()=>{shot=null;target=null;L("SourceTitle").Text="No window selected";UI<Image>("Snapshot").Source=null;Render();SetStatus("");});
        menu.IsOpen=true;
    }
    async Task Inspect(Target w){
        if(Busy)return;
        var source=new CancellationTokenSource();pending=source;SetBusy(true);
        SetStatus(w.Launch==null?"Reading the selected window…":"Opening "+w.App+"…");
        try{
            if(w.Launch!=null){
                var launch=w;w=await Task.Run(()=>Computer.Switch(launch,source.Token),source.Token);
                await Task.Delay(640,source.Token);
            }
            var f=await Observe(w,source.Token);source.Token.ThrowIfCancellationRequested();
            Display(f,null);Front();SetStatus("Review the preview. Send shares this window with the selected local model.");
        }catch(Exception e){SetStatus(e.Message);}
        finally{pending=null;source.Dispose();SetBusy(false);Footer();}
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
        UI<Image>("Snapshot").Source=img;Show("SnapHint",false);Render();
    }
    async Task<string> UseComputer(string goal,List<Turn> history,CancellationToken token){
        reviewCount=stepCount=0;reviewTime=0;
        fast=Auto?new FastPlan():null;
        await Task.Run(()=>Engine.Check(Engine.Model,true),token);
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
        var moves=new List<string>();Frame f=shot;
        var last="-";int repeats=0;string carried=null;bool transferred=false;
        const int maxSteps=24;
        for(int i=0;i<maxSteps;i++){
            token.ThrowIfCancellationRequested();
            if(f!=null&&i==0){
                // Compare like with like. An approved window gains a focus ring on activation.
                // Later iterations already have the frame captured immediately after the last step.
                Phase(f.Window,"Checking "+f.Window.App);
                if(f.Active||Auto)await Task.Run(()=>Computer.Focus(f.Window,token),token);
                var next=await Observe(f.Window,token);token.ThrowIfCancellationRequested();
                if(!f.Same(next)){
                    Display(next,null);
                    if(!await Confirm("The preview changed. Use the updated window for this task?","Use window",token))return "Stopped before sharing the changed window.";
                    if(Auto)await Task.Run(()=>Computer.Focus(f.Window,token),token);
                }
                f=next;Display(f,null);
            }
            token.ThrowIfCancellationRequested();
            string state="Step "+(i+1)+"   ·   "+(f==null?"Choosing an app":"Checking "+f.Window.App);
            SetStatus(state+"…");
            var foreground=Computer.GetForegroundWindow();
            if(foreground!=hwnd&&(f==null||foreground!=f.Window.Handle))return "You switched windows. Skyfall stopped.";
            Phase(foreground==hwnd?null:f.Window,state,true);
            var catalog=Computer.Catalog(f==null?null:f.Window);
            if(Auto&&(catalog.Any(x=>x.Launch==null&&ActionPolicy.Calculator(x))||(f!=null&&ActionPolicy.Calculator(f.Window))))
                catalog.RemoveAll(x=>x.Launch!=null&&ActionPolicy.Calculator(x));
            var a=fast==null?await Planner.Next(f,goal,moves,catalog,history,token,carried):
                await fast.Next(f,goal,moves,catalog,history,token,carried);
            token.ThrowIfCancellationRequested();
            control.Pointer.Check(token);
            if(Auto){
                var fg=Computer.GetForegroundWindow();
                if(fg!=hwnd&&(f==null||fg!=f.Window.Handle))
                    return "You switched windows. I paused before sending more input.";
            }
            if(a.Kind=="done"||a.Kind=="ask")return (string.IsNullOrWhiteSpace(a.Reason)?"Please review the window.":a.Reason);
            string description=a.Description();
            if(description==last){if(++repeats>=2&&!ActionPolicy.CalculatorKey(f,a.Control)) return "The same step was proposed again. I stopped to prevent a loop.";}else repeats=0;
            last=description;
            if(a.Kind=="switch"){
                var carry=f==null?"":(a.Text??"").Trim();
                if(carry.Length>500||carry.Any(char.IsControl))return "The value to carry between windows is too long or contains line breaks. Try a shorter selection.";
                var remember=carry.Length==0?"":"\nKeep this value for the task · “"+carry+"”";
                bool direct=Auto&&carry.Length==0&&ActionPolicy.MaySwitch(goal,a.Destination,catalog)&&
                    (a.Destination.Launch!=null||Computer.GetForegroundWindow()==hwnd);
                if(!direct&&!await Confirm(a.Destination.ToString()+remember+(Auto?
                    "\nUse this window with local Qwen for the task, including routine steps and short entries in empty local fields?":
                    "\nSwitch to this app to review its preview?"),Auto?"Allow window":"Continue",token))
                    return "Stopped before switching apps.";
                if(a.Destination.Launch==null&&a.Destination.Handle==IntPtr.Zero)return "This window is unavailable.";
                Phase(a.Destination,"Opening "+a.Destination.App);
                var w=await Task.Run(()=>Computer.Switch(a.Destination,token),token);
                Phase(w,"Reading "+w.App,true);
                await Task.Delay(w.ContentHandle==IntPtr.Zero?230:360,token);
                var fresh=await Observe(w,token);token.ThrowIfCancellationRequested();Display(fresh,null);
                bool known=Auto&&((direct&&ActionPolicy.Calculator(w))||
                    (!direct&&a.Destination.Launch==null&&fresh.Title==a.Destination.Title&&fresh.Window.Handle==a.Destination.Handle));
                if(!known){
                    if(!await Confirm("Send this preview to the local model and continue the task?","Continue",token))return "Stopped before sharing the new window.";
                    if(Auto)await Task.Run(()=>Computer.Focus(w,token),token);
                }
                carried=carry;transferred=false;
                if(carry.Length!=0)description+=" · Value from previous window "+Engine.Stringify(carry);
                f=fresh;
            }else if(a.Kind=="wait"){
                await Task.Delay(1100,token);
                if(f!=null){f=await Observe(f.Window,token);token.ThrowIfCancellationRequested();Display(f,null);}
            }else{
                if(f==null)throw new Exception("Select a window first.");
                Display(f,a);
                bool automatic=Auto&&ActionPolicy.Routine(a,f,goal,carried);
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
                await Task.Delay(automatic?150:310,token);
                if(Computer.GetForegroundWindow()!=f.Window.Handle){
                    var front=Computer.GetForegroundWindow();
                    var child=Computer.Windows().FirstOrDefault(x=>x.Handle==front&&
                        (x.ContentPid==0?x.Pid:x.ContentPid)==(f.Window.ContentPid==0?f.Window.Pid:f.Window.ContentPid));
                    if(child==null)return description+" was sent. A different window came forward. Choose it to continue.";
                    AddBubble("action",(i+1)+". "+description);
                    if(!await Confirm(child.ToString()+"\nA new window opened. Include it in this task?","Review window",token))return "Paused before reading the new window.";
                    var frame=await Observe(child,token);token.ThrowIfCancellationRequested();Display(frame,null);
                    if(!await Confirm("Continue with this new window and share its preview with the local model?","Continue",token))return "Paused before sharing.";
                    if(fast!=null)fast.Clear();
                    if(Auto)await Task.Run(()=>Computer.Focus(child,token),token);
                    f=frame;moves.Add(description);moves.Add("Changed window to "+f.Title);
                    continue;
                }
                Phase(f.Window,"Checking result",true);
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
                f=after;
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
        var match=Regex.Match(text,@"(?:^|\n)\x60{3}[^\r\n]*\r?\n([\s\S]*?)\r?\n\x60{3}(?:\s|$)");
        return match.Success?match.Groups[1].Value:null;
    }
    async Task Send(){
        string prompt=Box("Prompt").Text.Trim();
        if(Busy||hearing||prompt.Length==0)return;
        if(!online){await Connect();if(!online||Busy)return;}
        if(prompt.Length>6000){SetStatus("Please shorten your message to 6,000 characters.");return;}
        if(mode=="Code"&&Box("Editor").Text.Length>14500){SetStatus("Choose a smaller excerpt, up to 14,500 characters.");return;}
        if(!voiceTurn)Quiet();voiceTurn=false;
        var history=thread.turns.ToList();
        var watch=Stopwatch.StartNew();
        int run=++renderId;
        var source=new CancellationTokenSource();var token=source.Token;
        source.CancelAfter(TimeSpan.FromMinutes(mode=="Screen"?9:3));pending=source;
        var user=new Turn("user",prompt);
        thread.turns.Add(user);sessions.Remove(thread);sessions.Insert(0,thread);Recents();
        Box("Prompt").Clear();Render();
        AddBubble("user",prompt);
        TextBox answer=null;double first=0;
        Action<string> progress=s=>{
            win.Dispatcher.BeginInvoke(new Action(()=>{
                if(run!=renderId||!Busy||token.IsCancellationRequested||closing)return;
                if(answer==null){first=watch.Elapsed.TotalSeconds;answer=AddBubble("assistant","");}
                answer.Text=s;Scroll();SetStatus("Writing…");
            }));
        };
        try {
            string reply;
            SetStatus("Thinking locally…");
            if(mode=="Screen") {
                reply=await UseComputer(prompt,history,token);
                token.ThrowIfCancellationRequested();
                if(control!=null)control.Dispose();
                if(StillInTask())Front();
            } else if(mode=="Code"){
                string code=Box("Editor").Text;
                string question="File name: "+L("FileLabel").Text+"\nCurrent source:\n"+code+"\nUser request: "+prompt;
                if(codingWithOC){
                    SetStatus("OpenCode is working with the local model…");
                    string context=string.Join("\n",history.TakeLastSafe(4).Select(t=>t.role+": "+t.content.Substring(0,Math.Min(700,t.content.Length))));
                    reply=await Engine.Code(codeRule+"\nRecent conversation:\n"+context+"\n"+question,progress,token);
                }else reply=await Engine.Ask(codeRule,history,question,null,null,progress,token);
                token.ThrowIfCancellationRequested();
                string file=FileContent(reply);
                if(file!=null&&file.Length>0&&file!=code){
                    if(await Confirm("Use this proposal in the editor? You can edit it before saving. The original file stays intact.","Use code",token)){
                        Box("Editor").SelectAll();Box("Editor").SelectedText=file;Box("Editor").Select(0,0);Box("Editor").ScrollToHome();
                    }
                }
            } else {
                var image=attachment==null?null:Convert.ToBase64String(attachment);
                reply=await Engine.Ask(instructions,history,prompt,image,null,progress,token);
                attachment=null;
            }
            token.ThrowIfCancellationRequested();
            renderId++;
            if(answer==null)answer=AddBubble("assistant",reply);else answer.Text=reply;
            thread.turns.Add(new Turn("assistant",reply));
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
            Scroll();Say(reply);
        }catch(Exception e){
            renderId++;Quiet();
            if(control!=null)control.Dispose();
            if(mode!="Screen")Front();
            var reason=control!=null&&control.Yielded?"You took over. Skyfall stopped. Check the last action before continuing.":
                token.IsCancellationRequested?"Stopped or timed out. Check the last action.":e.Message;
            AddBubble("action",reason);SetStatus("Ready to retry.");thread.turns.Add(new Turn("assistant","[Stopped without completing the request]"));
        }finally{
            if(control!=null){control.Dispose();control=null;}
            Decide(false);pending=null;source.Dispose();Render();if(!closing&&win.IsActive)Box("Prompt").Focus();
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
        New("Screen");
        pending=new CancellationTokenSource();
        var card=Tests.Card(1);
        var action=Step.Decode("{\"action\":\"click\",\"id\":1}",card,new List<Target>());
        string goal="Please complete this card for me and tell me the final heading and number when it's done.";
        thread.turns.Add(new Turn("user",goal));sessions.Add(thread);Recents();
        AddBubble("user",goal);AddBubble("action","1. Click “Next”");Display(card,null);
        SetStatus("Step 2   ·   Checking Skyfall Lab…");SetBusy(true);render("Active",1144,754);
        Display(card,action);
        SetStatus("Step 2   ·   Checking SkyfallLab…");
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
