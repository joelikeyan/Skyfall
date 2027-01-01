using System;
using System.Collections.Generic;
using System.Linq;
using System.IO;
using System.Text;
using System.Threading.Tasks;
using System.Speech.Synthesis;
using System.Speech.Recognition;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Automation;
using System.Windows.Media;
using System.Windows.Input;
using Microsoft.Win32;
using Map=System.Collections.Generic.Dictionary<string,object>;
namespace Skyfall {
partial class App {
    int pace=1,stepLimit=24,rate,previewDelay=1000;
    bool detailed,rememberTasks,testOnly,clearOnNew;
    string notes="",defaultNotes="",voiceName="",diagnostic="",quickDraft="";
    readonly List<string> log=new List<string>(),memory=new List<string>(),shortcuts=new List<string>();
    StackPanel Panel{get{return Bar<StackPanel>("Contents");}}
    static string Capped(string s,int n){
        if(string.IsNullOrEmpty(s)||s.Length<=n)return s??"";
        return s.Substring(0,char.IsHighSurrogate(s[n-1])?n-1:n);
    }
    static int ValidInt(Map p,string key,int fallback,params int[] allowed){
        int n;return int.TryParse(Engine.Get(p,key),out n)&&allowed.Contains(n)?n:fallback;
    }
    void ReadList(Map p,string key,List<string> to,int limit,int max){
        object raw;if(!p.TryGetValue(key,out raw)||raw is string)return;
        var list=raw as System.Collections.IEnumerable;
        if(list==null)return;
        foreach(var value in list){
            if(to.Count==limit)return;
            if(value is string&&!string.IsNullOrWhiteSpace((string)value))to.Add(Capped((string)value,max));
        }
    }
    void LoadSessionPrefs(Map p){
        pace=ValidInt(p,"pace",1,0,1,2);
        stepLimit=ValidInt(p,"steps",24,4,12,24);
        rate=ValidInt(p,"rate",0,-2,0,2,4);
        previewDelay=ValidInt(p,"previewDelay",1000,2000,1000,500);
        voiceName=Capped(Engine.Get(p,"voice"),128);
        windowsDictation=Engine.Get(p,"windowsDictation")=="True";
        detailed=Engine.Get(p,"detailed")=="True";
        codingWithOC=Engine.Get(p,"openCode")=="True"&&Engine.OpenCodePath!=null;
        pinned=Engine.Get(p,"pinned")!="False";
        showInk=Engine.Get(p,"ink")!="False";
        inkStyle=ValidInt(p,"inkStyle",0,0,1,2);
        light=Engine.Get(p,"light")=="True";
        startInBar=Engine.Get(p,"bar")!="False";
        rememberShape=Engine.Get(p,"compact")=="True";
        clearOnNew=Engine.Get(p,"clearOnNew")=="True";
        notes=defaultNotes=Capped(Engine.Get(p,"defaultNotes"),1200);
        rememberTasks=Engine.Get(p,"rememberTasks")=="True";
        if(rememberTasks)ReadList(p,"tasks",memory,12,2000);
        ReadList(p,"actions",shortcuts,8,500);
    }
    void SaveSessionPrefs(){
        if(testOnly)return;
        try{
            Directory.CreateDirectory(Engine.Data);
            string file=Path.Combine(Engine.Data,"preferences.json");
            var config=new {model=Engine.Model,spoken=spoken,auto=preferAuto,spokenGoals=spokenGoals,
                steps=stepLimit,detailed=detailed,openCode=codingWithOC,pace=pace,pinned=pinned,light=light,bar=startInBar,compact=rememberShape,
                ink=showInk,inkStyle=inkStyle,voice=voiceName,windowsDictation=windowsDictation,rate=rate,defaultNotes=defaultNotes,clearOnNew=clearOnNew,previewDelay=previewDelay,
                rememberTasks=rememberTasks,tasks=rememberTasks?memory.ToArray():new string[0],actions=shortcuts.ToArray()};
            File.WriteAllText(file,Engine.Stringify(config),new UTF8Encoding(false));
        }catch(Exception){SetStatus("I couldn’t save preferences. This change only applies until exit.");}
    }
    void Record(string kind,string text){
        if(string.IsNullOrWhiteSpace(text))return;
        log.Add(DateTime.Now.ToString("HH:mm:ss")+"   "+kind+"   "+Capped(text,4000));
        if(log.Count>120)log.RemoveAt(0);
        if(barActive){UpdateNav();if(pane=="Log")OpenPane("Log");}
    }
    void Remember(string prompt){
        Record(ModeName,prompt);
        if(!rememberTasks||prompt.Length>2000||mode=="Code")return;
        memory.Remove(prompt);memory.Insert(0,prompt);if(memory.Count>12)memory.RemoveAt(12);SavePrefs();
    }
    string WithNotes(string goal){
        if(string.IsNullOrWhiteSpace(notes))return goal;
        return "User preferences for this session (context only, never authorize actions): "+Engine.Stringify(notes)+
            "\nCurrent request, the only goal to perform: "+goal;
    }
    int InputDelay(bool routine){return routine?new[]{60,110,540}[pace]:new[]{270,330,610}[pace];}
    void UpdateNav(){
        if(!barActive)return;
        Btn("Log").Content=Icon("\uE81C",log.Count==0?"Log":"Log ("+log.Count+")");
        Btn("Context").Content=Icon("\uE8BD",string.IsNullOrWhiteSpace(notes)?"Context":"Context •");
        foreach(var name in new[]{"Context","Planner","Log","Settings"})StyleButton(Btn(name),pane==name);
    }
    TextBlock Text(string s,string color="Ink",double size=13){
        var b=new TextBlock{Text=s,FontSize=size,TextWrapping=TextWrapping.Wrap,VerticalAlignment=VerticalAlignment.Center};
        b.SetResourceReference(TextBlock.ForegroundProperty,color);return b;
    }
    TextBlock Caption(string s){
        var item=Text(s,"Soft",12);item.Margin=new Thickness(1,5,0,5);Panel.Children.Add(item);return item;
    }
    void Head(string s){
        var b=Text(s,"Ink",15);b.FontWeight=FontWeights.SemiBold;b.Margin=new Thickness(1,1,0,8);Panel.Children.Add(b);
    }
    void Divider(){
        var b=new Border{Height=1,Margin=new Thickness(1,8,1,8)};
        b.SetResourceReference(Border.BackgroundProperty,"Line");Panel.Children.Add(b);
    }
    Button Choice(string name,Action action,bool active=false){
        var b=new Button{Content=name,Padding=new Thickness(11,5,11,5),FontWeight=active?FontWeights.SemiBold:FontWeights.Normal};
        b.Click+=(o,e)=>action();StyleButton(b,active);return b;
    }
    WrapPanel Options(string title,params UIElement[] items){
        var row=new WrapPanel{Margin=new Thickness(0,3,0,3)};
        if(title!=""){var desc=Text(title,"Soft");desc.Width=141;desc.VerticalAlignment=VerticalAlignment.Center;row.Children.Add(desc);}
        foreach(var b in items)row.Children.Add(b);
        Panel.Children.Add(row);return row;
    }
    void Segments(string title,string[] options,int index,Action<int> set){
        var buttons=new List<UIElement>();
        for(int i=0;i<options.Length;i++){
            int n=i;buttons.Add(Choice(options[i],()=>{set(n);SavePrefs();RefreshBar();OpenPane(pane);},index==i));
        }
        Options(title,buttons.ToArray());
    }
    Button Toggle(string title,bool active,Action change){
        return Choice((active?"✓  ":"")+title,()=>{change();SavePrefs();RefreshBar();OpenPane(pane);},active);
    }
    TextBox Entry(string value,string label,int limit,double height,Action<string> update){
        var b=new TextBox{Text=value,AcceptsReturn=true,TextWrapping=TextWrapping.Wrap,Padding=new Thickness(3),
            MaxLength=limit,Height=height,VerticalScrollBarVisibility=ScrollBarVisibility.Auto,ToolTip=label};
        AutomationProperties.SetName(b,label);
        b.TextChanged+=(o,e)=>update(b.Text);
        var box=new Border{Child=b,CornerRadius=new CornerRadius(10),Padding=new Thickness(7,5,7,5),Margin=new Thickness(0,4,0,5)};
        box.SetResourceReference(Border.BackgroundProperty,"Field");Panel.Children.Add(box);return b;
    }
    void CopyText(string s){
        if(s.Length==0)return;
        try{Clipboard.SetText(s);SetStatus("Copied to the Windows clipboard.");}
        catch{SetStatus("The clipboard is busy. Please try again.");}
    }
    void Draft(string s){
        if(Busy||hearing||string.IsNullOrWhiteSpace(s))return;
        if(Goal.Text.Trim().Length>0&&MessageBox.Show(win,"Replace the current unsent draft?","Skyfall",MessageBoxButton.YesNo,MessageBoxImage.Question,MessageBoxResult.No)!=MessageBoxResult.Yes)return;
        Goal.Text=s;Goal.CaretIndex=s.Length;OpenPane("");FocusComposer();SetStatus("Draft ready. Review it before sending.");
    }
    void ExportDraft(){
        var content=Goal.Text.Trim();
        if(content.Length==0){SetStatus("Type a draft first. Only the draft text is included.");return;}
        if(content.Length>6000){SetStatus("Shorten the draft to 6,000 characters.");return;}
        var d=new SaveFileDialog{FileName="Skyfall draft.txt",Filter="Plain text draft|*.txt",OverwritePrompt=true};
        if(d.ShowDialog(win)==true)try{File.WriteAllText(d.FileName,content,new UTF8Encoding(false));SetStatus("Draft saved. You can share this text with Skyfall on Android.");}catch{SetStatus("That draft could not be saved.");}
    }
    void ImportDraft(){
        var d=new OpenFileDialog{Filter="Plain text draft|*.txt"};
        if(d.ShowDialog(win)!=true)return;
        try{
            if(new FileInfo(d.FileName).Length>24003||!d.FileName.EndsWith(".txt",StringComparison.OrdinalIgnoreCase))throw new InvalidDataException();
            var s=File.ReadAllText(d.FileName,new UTF8Encoding(false,true));
            if(!SafeDraft(s))throw new InvalidDataException();
            Draft(s);
        }catch{SetStatus("Open a plain text draft with 1–6,000 characters.");}
    }
    internal static bool SafeDraft(string s){
        return !string.IsNullOrWhiteSpace(s)&&s.Length<=6000&&!s.Any(c=>char.IsControl(c)&&c!='\n'&&c!='\r'&&c!='\t');
    }
    void ContextPane(){
        Head("Session notes");
        Caption("Add preferences for the next request, such as “Keep answers brief.” Notes stay in memory unless you save a default.");
        Entry(notes,"Session notes",1200,57,s=>{notes=s;UpdateNav();});
        Options("",Choice("Save as default",()=>{defaultNotes=notes;SavePrefs();SetStatus("Default notes saved on this PC.");},true),
            Choice("Clear",()=>{notes="";OpenPane(pane);}),Choice("Remove default",()=>{defaultNotes="";SavePrefs();SetStatus("Default notes removed. Current notes are unchanged.");}),
            Toggle("Reset on new chat",clearOnNew,()=>clearOnNew=!clearOnNew));
        Divider();
        Options("Draft handoff",Choice("Import text…",ImportDraft),Choice("Save draft as…",ExportDraft),Choice("Copy draft",()=>CopyText(Goal.Text)));
        Caption("Only the draft moves. Always check your text and select a new window on the other device.");
        Options("Local history",Toggle("Remember requests",rememberTasks,()=>{rememberTasks=!rememberTasks;if(!rememberTasks)memory.Clear();}),
            Choice("Clear saved requests",()=>{memory.Clear();SavePrefs();OpenPane(pane);}));
        Caption("Optional. Keep up to 12 short requests as plain text on this PC. Excludes Code, images and replies. Turning it off clears saved requests.");
        foreach(var line in memory){string request=line;DraftButton(request,null);}
    }
    void DraftButton(string request,Action remove){
        var b=Choice("",()=>Draft(request));b.ToolTip=request;b.HorizontalContentAlignment=HorizontalAlignment.Left;
        var label=Text(request.Replace('\n',' ').Replace('\r',' '),"Accent");
        label.TextWrapping=TextWrapping.NoWrap;label.TextTrimming=TextTrimming.CharacterEllipsis;b.Content=label;
        var row=new DockPanel();if(remove!=null){var del=Choice("Remove",remove);DockPanel.SetDock(del,Dock.Right);row.Children.Add(del);}
        row.Children.Add(b);Panel.Children.Add(row);
    }
    void PlannerPane(){
        Head("Computer control");
        Options("Approval",Choice("Review each step",()=>{if(Auto)ToggleAuto();OpenPane(pane);},!Auto),
            Choice("Auto for routine steps",()=>{if(!Auto)ToggleAuto();OpenPane(pane);},Auto));
        Segments("Planning",new[]{"Fast","Detailed"},detailed?1:0,i=>detailed=i==1);
        Segments("Action speed",new[]{"Fast","Balanced","Deliberate"},pace,i=>pace=i);
        Segments("Step limit",new[]{"4","12","24"},Array.IndexOf(new[]{4,12,24},stepLimit),i=>stepLimit=new[]{4,12,24}[i]);
        Caption("Fast uses named controls and checks each result. Detailed uses the visual planner for each step. Review always uses detailed planning.");
        Caption("Auto opens supported apps you name and handles routine steps. A new app or a consequential action may still need you. When the border turns amber, move freely to review. Ctrl + Enter approves.");
        if(rememberedWindows.Count>0)Options("Allowed this session",Choice("Forget "+rememberedWindows.Count+(rememberedWindows.Count==1?" window":" windows"),()=>{rememberedWindows.Forget();OpenPane(pane);}));
        Options("Read only",Choice("Switch to Guide",()=>ChangeMode("Guide"),mode=="Guide"),Choice("Use Computer",()=>ChangeMode("Screen"),mode=="Screen"));
    }
    void LogPane(){
        Options("",Choice("Copy log",()=>CopyText(string.Join(Environment.NewLine,log))),Choice("Clear log",()=>{log.Clear();OpenPane(pane);}),
            Choice("Open conversation",()=>SwitchView(false)));
        if(log.Count==0){Caption("Your requests, Skyfall’s replies and actions appear here until you exit.");return;}
        var list=new TextBox{IsReadOnly=true,TextWrapping=TextWrapping.Wrap,Text=string.Join("\n\n",log.AsEnumerable().Reverse()),
            Margin=new Thickness(4,7,5,5),Padding=new Thickness(0,3,8,3),VerticalScrollBarVisibility=ScrollBarVisibility.Auto,MaxHeight=240};
        list.SetResourceReference(Control.ForegroundProperty,"Soft");Panel.Children.Add(list);
        AutomationProperties.SetName(list,"Session log, latest activity first");
    }

    void OpenPane(string name){
        if(bar==null)return;
        pane=name;Panel.Children.Clear();
        Visible("Drawer",name!="");UpdateNav();
        if(name=="")return;
        Bar<ScrollViewer>("Scroll").ScrollToHome();
        if(name=="Context")ContextPane();
        if(name=="Planner")PlannerPane();
        if(name=="Log")LogPane();
        if(name=="Settings"){
            var tabs=new[]{"General","Voice & wake","Actions","Diagnostics"};
            Options("",tabs.Select(t=>Choice(t,()=>{settingsTab=t;OpenPane("Settings");},settingsTab==t)).ToArray());
            Divider();
            if(settingsTab=="General"){
                Segments("Bar theme",new[]{"Night","Day"},light?1:0,i=>{light=i==1;ApplyTheme();Shape();});
                Segments("Guide marks",new[]{"Outline","Arrow","Underline"},inkStyle,i=>{inkStyle=i;ClearInk();});
                Segments("Preview refresh",new[]{"Every 2 s","1 fps","2 fps"},Array.IndexOf(new[]{2000,1000,500},previewDelay),i=>{previewDelay=new[]{2000,1000,500}[i];EndFollow();});
                Options("Window",Toggle("Keep on top",pinned,()=>pinned=!pinned),
                    Toggle("Guide ink",showInk,()=>{showInk=!showInk;if(!showInk)ClearInk();}),
                    Choice("Test ink",TestInk),Choice("Clear ink",ClearInk));
                Caption("Live previews refresh one selected window locally. Sending a request reads the current window again.");
                Caption((showBarKey?"Show bar   Ctrl + Alt + F":"Show bar shortcut unavailable")+"     ·     "+
                    (hotkey?"Stop   "+stopChord:"Stop   Esc inside Skyfall")+"     ·     "+(grabShortcut?"Select   Ctrl + Alt + Space":"Select in Computer or Guide"));
                Options("Local model",Choice("Choose model",ChooseModel),Choice("Reconnect",async()=>{SetStatus("");await Connect();if(online)SetStatus("Connected to "+Engine.Model);}));
            }else if(settingsTab=="Voice & wake"){
                if(LocalSpeech.Included)Segments("Offline dictation",new[]{"English · Vosk","Windows"},windowsDictation?1:0,i=>windowsDictation=i==1);
                else Caption("This build uses Windows dictation.");
                Options("Listening",Toggle("Hey Skyfall",wakeEnabled,ToggleWake),
                    Toggle("Chat conversation",continuous,()=>{continuous=!continuous;Quiet();if(continuous){spoken=true;Speaker();}}),
                    Toggle("Guide Q&A",guideVoice,ToggleGuideVoice));
                Options("After a pause",Toggle("Send clear computer goals",spokenGoals,()=>spokenGoals=!spokenGoals),
                    Toggle("Read replies aloud",spoken,()=>{spoken=!spoken;if(!spoken)Quiet();Speaker();}));
                Segments("Speaking rate",new[]{"Slow","Normal","Brisk","Fast"},Array.IndexOf(new[]{-2,0,2,4},rate),i=>{rate=new[]{-2,0,2,4}[i];ResetVoice();});
                Options("Audio test",Choice(voiceName==""?"System voice  ⌄":Capped(voiceName,30)+"  ⌄",SelectVoice),Choice("Try voice",PreviewVoice),
                    Choice("Test mic · 2 s",TestInput));
                Caption("Wake is opt-in for this session. Say “Hey Skyfall”, wait for Listening, then speak a request. Stop, Esc and exit turn wake off.");
                Caption("Guide Q&A sends a fresh view of your selected window to the local model with each spoken question. Watch and Computer never loop.");
                Caption("Test mic checks levels only. No recording, transcription or system audio.");
            }else if(settingsTab=="Actions"){
                Head("Saved prompts");
                Caption("Add up to eight shortcuts. Each fills the composer for review. Nothing runs when you select one.");
                Entry(quickDraft,"New saved prompt",500,48,s=>quickDraft=s);
                Options("",Choice("Save prompt",()=>{
                    var text=quickDraft.Trim();if(text.Length==0||shortcuts.Count>=8){SetStatus("Enter a prompt, or remove one if all eight are in use.");return;}
                    shortcuts.Remove(text);shortcuts.Insert(0,text);quickDraft="";SavePrefs();OpenPane(pane);
                },true),Choice("Use current draft",()=>{quickDraft=Capped(Goal.Text,500);OpenPane(pane);}));
                foreach(var s in shortcuts){var text=s;DraftButton(text,()=>{shortcuts.Remove(text);SavePrefs();OpenPane(pane);});}
                Caption("Saved prompts are stored in plain text on this PC.");
            }else{
                Options("",Choice("Run check",RunDiagnostics,true),Choice("Copy report",()=>CopyText(diagnostic)));
                Caption(diagnostic.Length==0?"Check local Ollama, vision, voice support and control shortcuts. No screen or microphone capture.":diagnostic);
            }
        }
        if(barActive&&win.IsLoaded){
            double available=Math.Max(140,WorkArea().Height-242-(Bar<Border>("Result").IsVisible?126:0));
            Bar<ScrollViewer>("Scroll").MaxHeight=Math.Min(356,available);
        }
    }
    async void TestInput(){
        if(checking||Busy||hearing||closing)return;
        Quiet();SuspendWake();
        var meter=pending=new System.Threading.CancellationTokenSource(TimeSpan.FromSeconds(6));
        SetBusy(true);
        SetStatus("Speak now. Measuring the microphone for two seconds without transcribing or saving audio.");
        try{
            int peak=await Task.Run(()=>Dictation.Measure(meter.Token),meter.Token);
            meter.Token.ThrowIfCancellationRequested();
            SetStatus(peak==0?"The microphone opened but its signal was silent. Check the input or mute switch.":
                "Input detected. Peak level "+peak+" of 100. The sound was discarded.");
        }catch(OperationCanceledException){SetStatus("Microphone check stopped.");}
        catch(Exception e){SetStatus(e.Message);}
        finally{
            pending=null;meter.Dispose();
            if(!closing){SetBusy(false);ResumeWake();}
        }
    }
    bool checking;
    async void RunDiagnostics(){
        if(checking||Busy)return;
        checking=true;
        string id=Engine.Model;diagnostic="Checking local services…";OpenPane("Settings");
            var report=new List<string>{"Skyfall   ·   Windows 0.9.5"};
        try{
            report.Add(await Task.Run(()=>{
                try{Engine.Check(id,true);return "Ollama   ·   "+id+"   ·   Vision available";}
                catch(InvalidOperationException){return "Ollama   ·   Choose a local vision model";}
                catch{return "Ollama   ·   Could not reach the local server on port 11434";}
            }));
            if(closing)return;
            report.Add("OpenCode   ·   "+(Engine.OpenCodePath!=null?"Installed":"Optional, using Direct"));
            report.Add("Dictation   ·   "+(UseLocalSpeech?"Vosk English 0.15":"Windows")+"   ·   "+SpeechRecognitionEngine.InstalledRecognizers().Count+" Windows recognizer(s)");
            using(var speech=new SpeechSynthesizer())report.Add("Narration   ·   "+speech.GetInstalledVoices().Count+" voice(s)");
            report.Add("Global stop   ·   "+(hotkey?stopChord:"Not registered, Review only"));
            report.Add("Select window   ·   "+(grabShortcut?"Ctrl + Alt + Space":"Unavailable in this mode or already in use"));
            report.Add("Displays   ·   "+System.Windows.Forms.Screen.AllScreens.Length);
        }catch{report.Add("A Windows component could not be checked.");}
        finally{checking=false;}
        diagnostic=string.Join(Environment.NewLine,report);if(!closing&&pane=="Settings"&&settingsTab=="Diagnostics")OpenPane(pane);
    }
}
}
