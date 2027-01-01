#if TEST
using System;
using System.Linq;
using System.IO;
using System.Collections.Generic;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using System.Speech.Synthesis;
using System.Threading;
namespace Skyfall {
static class BarTests {
    internal const string WatchGoal="Let me know when the heading says OCEAN. Report the number beside OCEAN once you see it.";
    internal static int WatchModel(){
        const string file="watch-check.txt";File.WriteAllText(file,"Synthetic pages. No live windows.\n");
        try{
            var wait=WatchFinding.Read(Tests.Card(0),WatchGoal,CancellationToken.None).GetAwaiter().GetResult();
            var found=WatchFinding.Read(Tests.Card(1),WatchGoal,CancellationToken.None).GetAwaiter().GetResult();
            File.AppendAllText(file,wait.State+" · "+wait.Answer+"\n"+found.State+" · "+found.Answer);
            if(wait.State!="waiting"||found.State!="seen"||!found.Answer.Contains("26"))return 1;
            return 0;
        }catch(Exception e){File.AppendAllText(file,e.Message);return 2;}
    }
    internal static int Wake(){
        const string file="wake-check.txt";File.WriteAllText(file,"Synthetic audio, no microphone.\n");
        try{
            foreach(string words in new[]{"hey skyfall","stop skyfall","the lake is quiet"}){
                using(var wave=new MemoryStream())
                using(var voice=new SpeechSynthesizer())
                using(var engine=App.WakeRecognizer()){
                    voice.SetOutputToWaveStream(wave);voice.Speak(words);voice.SetOutputToNull();
                    wave.Position=0;engine.SetInputToWaveStream(wave);
                    var r=engine.Recognize();var recognized=r==null?"":r.Text.ToLowerInvariant();
                    File.AppendAllText(file,words+" -> "+recognized+" ("+(r==null?0:r.Confidence).ToString("0.00")+")\n");
                    if(words=="the lake is quiet"){if(r!=null&&r.Confidence>=0.60)return 2;}
                    else if(words!=recognized||r.Confidence<(words.StartsWith("stop")?0.60:0.78))return 1;
                }
            }
            return 0;
        }catch(Exception e){File.AppendAllText(file,e.Message);return 3;}
    }
    internal static int GuideModel(){
        string file="guide-check.txt";
        try{
            var frame=Tests.Card(0);
            var result=GuideAnswer.Ask(frame,"What is the heading and number? Point to the button that takes me forward.",new List<Turn>(),CancellationToken.None).GetAwaiter().GetResult();
            File.WriteAllText(file,result.Text+"\nMark: "+(result.Mark==null?"none":result.Mark.Name));
            return result.Mark!=null&&result.Mark.Id==1&&result.Text.Contains("74")?0:1;
        }catch(Exception e){File.WriteAllText(file,e.Message);return 1;}
    }
    public static int Run(){
        string file="bar-check.txt";File.WriteAllText(file,"");
        int tests=0;
        Action<bool,string> check=(ok,name)=>{
            File.AppendAllText(file,(ok?"PASS  ":"FAIL  ")+name+"\n");if(!ok)throw new Exception(name);tests++;
        };
        try{
            var app=new App();
            app.TestViews(check);
            SpeechChecks(check);
            var frame=Tests.Card(0);var next=Tests.Card(1);
            check(App.CanRefresh(frame,next),"Preview stays in selected window");
            check(WatchFinding.Changed(frame,next),"Watch notices a different page");
            var same=Tests.Card(0);
            same.Sample[0]=0xFFFFFF;
            check(!WatchFinding.Changed(frame,same),"Ignore an isolated animation pixel");
            for(int i=1;i<20;i++)same.Sample[i]=0xFFFFFF;
            check(WatchFinding.Changed(frame,same),"Watch notices a smaller visual change");
            next.Title="Different";
            check(!App.CanRefresh(frame,next),"Stop preview on title change");
            next.Title=frame.Title;next.Window.Pid=333;
            check(!App.CanRefresh(frame,next),"Reject another process");
            var display=new Rect(0,0,1440,900);
            var bar=new Rect(360,275,720,350);
            var mark=new Rect(650,410,160,70);
            int side;
            var arrow=App.MarkArea(mark,display,1,out side);
            check(side==1&&arrow.Left>mark.Right&&display.Contains(arrow),"Guide arrow points in from available space");
            arrow=App.MarkArea(new Rect(1415,540,24,20),display,1,out side);
            check(side==-1&&arrow.Right<1415&&display.Contains(arrow),"Mirror arrow at screen edge");
            arrow=App.MarkArea(new Rect(0,0,1440,130),display,1,out side);
            check(side==0&&arrow.Width>1440,"Wide targets get an outline");
            check(App.MarkArea(mark,display,2,out side).Contains(new Point(722,mark.Bottom)),"Underline follows lower edge");
            var placed=App.FreeSpot(display,bar,mark);
            check(!new Rect(placed,bar.Size).IntersectsWith(mark),"Uncover a guide mark");
            check(App.FreeSpot(display,bar,new Rect(10,10,100,100))==bar.Location,"Respect a bar that is out of the way");
            check(GuideAnswer.Decode(frame,"{\"control\":1,\"answer\":\"Next\"}").Mark.Name=="Next","Resolve named control from selected frame");
            check(GuideAnswer.Decode(frame,"{\"control\":3,\"answer\":\"Next\"}").Mark==null,"Ignore unknown label");
            check(GuideAnswer.Decode(frame,"{\"control\":0,\"answer\":\"No\",\"action\":\"click\"}").Mark==null,"No action decoded in Guide");
            frame.Controls[0].Box=new System.Drawing.Rectangle(-10,-10,100,20);
            check(GuideAnswer.Decode(frame,"{\"control\":1,\"answer\":\"Next\"}").Mark==null,"Reject off-window mark");
            check(!App.SafeDraft("\u0000")&&!App.SafeDraft("  ")&&!App.SafeDraft(new string('a',6001)),"Reject malformed handoffs");
            check(App.SafeDraft("Read this.\nLeave the file untouched. 🌙"),"Plain Unicode draft");
            check(!App.ClearSpeech(true,true,0.89f)&&App.ClearSpeech(true,true,0.91f),"Hold unsure offline Computer requests for review");
            check(!App.ClearSpeech(true,false,0.79f)&&App.ClearSpeech(true,false,0.86f),"Hold unsure offline Chat requests for review");
            check(!App.ClearSpeech(false,true,0.64f)&&!App.ClearSpeech(false,false,0.44f),"Windows dictation confidence gates");
            check(Dictation.Level(new byte[]{0,128})==100&&Dictation.Level(new byte[1024])==0,"PCM handles negative peaks and silence");
            var diff=ChangeSet.Compare("a\r\nb\r\nc","a\nz\nc");
            check(diff.Removed==1&&diff.Inserted==1&&diff.Preview.Contains("- b")&&diff.Preview.Contains("+ z"),"Diff highlights one change");
            check(ChangeSet.Compare("","first").Inserted==1,"New file");
            check(ChangeSet.Compare("last","").Removed==1,"Delete line in proposal");
            const string one="\x60\x60\x60python\nx = 2\n\x60\x60\x60";
            check(App.CodeProposal("x = 1\r\n",one)=="x = 2\r\n","Keep final newline and CRLF");
            check(App.CodeProposal("x = 2\n",one)==null,"Do not offer an unchanged file");
            check(App.CodeProposal("x = 1",one+"\n"+one)==null,"Never silently choose an alternative");
            check(App.CodeSummary("A new function.\n"+one)=="A new function.","Remove duplicate code from the review");
            check(App.CodeProposal("x = 1","\x60\x60\x60py\npartial")==null,"Incomplete file stays in chat");
            check(ChangeSet.Compare(string.Concat(Enumerable.Repeat("a\n",1700)),string.Concat(Enumerable.Repeat("b\n",1700))).Inserted==1700,"Bounded large diff");
            File.AppendAllText(file,tests+" tests passed.\n");return 0;
        }catch(Exception e){File.AppendAllText(file,e.ToString());return 1;}
    }
    static void SpeechChecks(Action<bool,string> check){
        var heard=new List<string>();
        var flow=new SpeechFlow(heard.Add);
        const string sample="  Dr. Green saw 3.14 stars. More are visible! A final word";
        foreach(int i in Enumerable.Range(1,sample.Length))flow.Push(sample.Substring(0,i));
        check(heard.SequenceEqual(new[]{"Dr. Green saw 3.14 stars.","More are visible!"}),"First phrases before the end, initials and decimal preserved");
        flow.Push(sample.Trim(),true);flow.Push(sample,true);
        check(heard.Count==3&&heard.Last()=="A final word","Flush the final fragment exactly once");
        heard.Clear();flow=new SpeechFlow(heard.Add);
        const string fence="\u0060\u0060\u0060";
        string markdown="Here is a sample.\n"+fence+"cs\nA long block. Keep it quiet.\n"+fence+"\nThat’s it.";
        foreach(int i in Enumerable.Range(1,markdown.Length))flow.Push(markdown.Substring(0,i));
        flow.Push(markdown,true);
        check(heard.SequenceEqual(new[]{"Here is a sample.","Code is shown in the reply.","That’s it."}),"Streamed code block stays silent");
        heard.Clear();flow=new SpeechFlow(heard.Add);
        flow.Push("Here. "+fence+"Incomplete code. A secret.",true);
        check(heard.Count==2&&!heard.Any(t=>t.Contains("Incomplete")),"Unclosed code fence stays silent");
        heard.Clear();flow=new SpeechFlow(heard.Add);
        flow.Push("One. Two");flow.Cancel();flow.Push("One. Two. Three.",true);
        check(heard.SequenceEqual(new[]{"One."}),"Cancelled voice cannot resume on a late packet");
        heard.Clear();flow=new SpeechFlow(heard.Add);
        string sentence=string.Join(" ",Enumerable.Repeat("Aurora",45).ToArray());
        flow.Push(sentence);check(heard.Count>0,"Start a long answer before punctuation");
        flow.Push(sentence,true);check(string.Join(" ",heard)==sentence,"No skipped or repeated words on long answers");
    }
}
partial class App {
    internal int TestProposals(){
        const string report="code-check.txt";
        File.WriteAllText(report,"Synthetic editor and one read-only dependency. No input or code execution.\n");
        New("Code");
        const string original="def price(n):\r\n    return n\r\n";
        Box("Editor").Text=original;L("FileLabel").Text="checkout.py";
        references.Add("rates.py","UNIT_PRICE = 17\n");
        const string prompt="Change price(n) to return the number of units times the unit price. Import the named constant from the supplied rates module. Do not hardcode the value. Return the complete checkout.py file.";
        int failures=0;
        foreach(bool viaAgent in new[]{false,true}){
            codingWithOC=viaAgent;
            string label=viaAgent?"OpenCode":"Direct";
            if(viaAgent&&Engine.OpenCodePath==null){File.AppendAllText(report,"SKIP OpenCode unavailable.\n");continue;}
            var timer=System.Diagnostics.Stopwatch.StartNew();
            try{
                using(var cancel=new CancellationTokenSource(TimeSpan.FromMinutes(2))){
                    var answer=ProposeCode(original,prompt,new List<Turn>(),t=>{},cancel.Token).GetAwaiter().GetResult();
                    var next=CodeProposal(original,answer);
                    if(next==null)throw new InvalidOperationException("No single proposal. "+answer);
                    var diff=ChangeSet.Compare(original,next);
                    File.AppendAllText(report,label+"   "+timer.Elapsed.TotalSeconds.ToString("0.00")+" s\n"+diff.Preview+"\n");
                    if(!next.Contains("UNIT_PRICE")||!next.Contains("import")||!next.Contains("rates")||next.Contains("17")||
                       !next.Contains("*")||!next.Contains("price(")||diff.Removed!=1||diff.Inserted<2||Box("Editor").Text!=original||
                       references["rates.py"]!="UNIT_PRICE = 17\n")
                        throw new InvalidOperationException("Review unexpected proposal.");
                    File.AppendAllText(report,"PASS proposed edit, sources unchanged.\n");
                }
            }catch(Exception e){failures++;File.AppendAllText(report,label+" FAIL "+e.Message+"\n");}
        }
        return failures;
    }
    internal void TestViews(Action<bool,string> check){
        testOnly=true;rememberShape=false;online=true;hotkey=true;grabShortcut=true;
        SwitchView(true);
        check(barActive&&UI<Grid>("Workspace").Visibility==Visibility.Collapsed,"Floating bar alone");
        Goal.Text="Test 315";check(Box("Prompt").Text==Goal.Text,"Bar draft moves to workspace");
        SwitchView(false);Box("Prompt").Text+=" moon";
        SwitchView(true);check(Goal.Text=="Test 315 moon","Workspace draft moves back");
        online=false;checkedModels=false;Compact(true);
        check(small,"Startup keeps compact view while checking the local server");
        checkedModels=true;RefreshBar();
        check(!small,"Failed connection reveals recovery controls");
        online=true;
        Compact(true);check(small&&Goal.Text=="Test 315 moon","Collapse preserves composer");
        Compact(false);check(!small&&Btn("Mode").Content.ToString().StartsWith("Computer"),"Expand restores controls");
        var f=Tests.Card(0);Display(f,null);
        guideVoice=continuous=true;
        check(!ConversationReady,"Computer never loops on speech");
        ChangeMode("Guide");check(mode=="Guide"&&shot==f&&Goal.Text=="Test 315 moon","Guide keeps selected preview and draft");
        check(ConversationReady,"Opted-in Guide Q&A uses the selected window");
        WatchMode(true);check(watchRequested&&!Busy&&shot==f&&mode=="Guide","Arming Watch starts no capture");
        check(!ConversationReady,"Watch never loops on speech");
        DismissResult();check(shot==null&&target==null&&!watchRequested&&!ConversationReady,"Dismiss releases the selected screen and disarms Watch");
        Display(f,null);WatchMode(true);
        ChangeMode("Talk");check(!Desktop&&shot==null&&target==null,"Chat releases screen");
        check(!watchRequested,"Watch cannot carry over into Chat");
        check(ConversationReady,"Chat conversation after opt-in");
        continuous=guideVoice=false;
        check(Btn("LiveChat").Visibility==Visibility.Visible&&!liveChat,"Talk live is opt-in and visible in Chat");
        Goal.Text="Draft stays here";
        ToggleLiveChat();
        check(!hearing&&!voiceOn&&!liveChat&&Goal.Text=="Draft stays here","Starting live voice cannot discard a draft");
        Goal.Text="";
        speaking=true;SetBusy(false);
        check(StopButton&&Btn("Submit").ToolTip.ToString()=="Stop","Visible Stop stays available through playback");
        Goal.Text="New question";
        check(!StopButton&&Btn("Submit").ToolTip.ToString()=="Send","A new typed question can interrupt playback");
        speaking=false;Goal.Text="";SetBusy(false);
        check(!ConversationReady,"Dictation stays in the composer by default");
        MeterSample(250);check(((Border)Bar<StackPanel>("Meter").Children[6]).Height==22,"Clamp microphone meter");
        MeterSample(-3);check(((Border)Bar<StackPanel>("Meter").Children[6]).Height==4,"Meter handles silence");
        notes="Prefer bullet points.";check(WithNotes("Answer").Contains("bullet points")&&!Goal.Text.Contains(notes),"Notes stay separate");
        ReleaseTarget();check(!following&&shot==null,"Release clears preview");
        check(!wakeEnabled&&wakeEar==null&&!following,"No automatic wake or screen feed");
        for(int i=0;i<130;i++)Record("Test","Test "+i);
        check(log.Count==120&&!log.First().EndsWith("Test 0"),"Session log is bounded");
        OpenPane("Log");check(pane=="Log"&&Panel.Children.Count>=2,"Log view");
        OpenPane("");Goal.Clear();Draft("Draft only");check(Goal.Text=="Draft only"&&!Busy,"Imported text never starts an action");
        pace=0;int quick=InputDelay(true);pace=2;check(InputDelay(true)>quick,"Action pacing is applied");
        ChangeMode("Code");references.Add("other.cs","const int number=16;");
        check(ProjectQuestion("code","go").Contains("number=16")&&ReferenceSize()>0,"Explicit related file context");
        New("Screen");check(ReferenceSize()==0,"Reference files released");
    }
    void BarLayouts(Action<string,int,int> render){
        testOnly=true;online=true;hotkey=grabShortcut=showBarKey=true;
        notes="";rememberShape=false;preferAuto=true;pinned=true;light=false;spoken=false;wakeEnabled=false;
        Engine.Model=Engine.Default;log.Clear();New("Screen");ApplyTheme();SwitchView(true);
        var root=(FrameworkElement)win.Content;
        Action<string> snap=file=>{
            int width=small?536:742;
            root.Measure(new Size(width,double.PositiveInfinity));root.UpdateLayout();
            render(file,width,(int)Math.Ceiling(root.DesiredSize.Height));
        };
        snap("Bar");Compact(true);snap("Mini");Compact(false);
        ChangeMode("Talk");spoken=true;Speaker();RefreshBar();
        Reply("For a clear view of the meteor shower, find a dark spot with a wide view of the sky. Give your eyes about 20 minutes to adjust.");
        SetStatus("Ready for your next question.");snap("Chat");
        Reply("");SetStatus("");spoken=false;Speaker();ChangeMode("Screen");RefreshBar();
        Bar<ScrollViewer>("Scroll").MaxHeight=356;
        hearing=true;SetBusy(false);SetStatus("Listening · pause to send the goal. Esc cancels.");
        foreach(int value in new[]{4,18,53,86,29,12,3})MeterSample(value);
        snap("Listening");hearing=false;SetBusy(false);SetStatus("");
        OpenPane("Planner");snap("Planner");
        OpenPane("Context");snap("Context");
        foreach(string key in new[]{"General","Voice & wake","Actions","Diagnostics"}){
            settingsTab=key;OpenPane("Settings");snap("Settings"+key.Split(' ')[0]);
        }
        light=true;ApplyTheme();Shape();OpenPane("");snap("Day");
        light=false;ApplyTheme();Shape();ChangeMode("Guide");Display(Tests.Card(0),null);
        Reply("The heading is LAKE 74. Select Next, just below the heading, to go forward.");
        SetStatus("View only   ·   Local Qwen   ·   No input sent");snap("Guide");
        var demo=new Canvas{Width=680,Height=440,Background=new ImageBrush(ImageFrom(new MemoryStream(shot.Picture)))};
        var box=shot.Controls[0].Box;
        int direction;
        var area=MarkArea(new Rect(box.Left,box.Top,box.Width,box.Height),new Rect(0,0,680,440),1,out direction);
        var arrow=InkArt(1,direction);arrow.Width=area.Width;arrow.Height=area.Height;
        Canvas.SetLeft(arrow,area.Left);Canvas.SetTop(arrow,area.Top);demo.Children.Add(arrow);
        demo.Measure(new Size(680,440));demo.Arrange(new Rect(0,0,680,440));demo.UpdateLayout();
        var bmp=new RenderTargetBitmap(680,440,96,96,PixelFormats.Pbgra32);bmp.Render(demo);
        var inkPng=new PngBitmapEncoder();inkPng.Frames.Add(BitmapFrame.Create(bmp));
        using(var dest=File.Create("Mark.png"))inkPng.Save(dest);
    }
}
}
#endif
