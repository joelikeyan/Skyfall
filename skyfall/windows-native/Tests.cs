using System;
using System.Diagnostics;
using System.Speech.Recognition;
using System.Speech.Synthesis;
using System.Windows;
using System.Threading;
using System.Threading.Tasks;
using System.Linq;
using System.IO;
using System.Collections.Generic;
using System.Text;
using Forms=System.Windows.Forms;
using Drawing=System.Drawing;
using System.Reflection;

namespace Skyfall {
static class Tests {
    // Fully offline model test. Only in-memory drawings and made-up app names.
    internal static Frame Card(int i){
        var r=new Drawing.Rectangle(0,0,680,440);
        var f=new Frame{Window=new Target{App="SkyfallLab",Title="Skyfall Lab"},Title="Skyfall Lab",Bounds=r,Sample=new int[160*96]};
        var btn=new Drawing.Rectangle(190,184,300,70);
        var edit=new Drawing.Rectangle(140,332,400,44);
        var label=new[]{"Next","Finish","Done"}[i];
        f.Captions.Add(new[]{"LAKE 74","OCEAN 26","COMPLETE 58"}[i]);
        f.FocusLabel=i<2?"1 Button "+label:null;
        if(i!=2)f.Controls.Add(new ControlInfo{Id=1,Name=label,Box=btn,Role="Button"});
        else f.Disabled.Add("Button "+label);
        f.Controls.Add(new ControlInfo{Id=2,Name="Notes",Box=edit,Role="Edit"});
        using(var b=new Drawing.Bitmap(r.Width,r.Height))
        using(var g=Drawing.Graphics.FromImage(b))
        using(var font=new Drawing.Font("Segoe UI",30))
        using(var sub=new Drawing.Font("Segoe UI",18))
        using(var fmt=new Drawing.StringFormat{Alignment=Drawing.StringAlignment.Center,LineAlignment=Drawing.StringAlignment.Center}){
            g.Clear(Drawing.Color.FromArgb(15,24,46));
            g.DrawString(new[]{"LAKE 74","OCEAN 26","COMPLETE 58"}[i],font,Drawing.Brushes.White,new Drawing.Rectangle(30,36,620,112),fmt);
            g.FillRectangle(i==2?Drawing.Brushes.Gray:Drawing.Brushes.RoyalBlue,btn);
            g.DrawString(label,sub,Drawing.Brushes.White,btn,fmt);
            g.DrawString("Notes",sub,Drawing.Brushes.White,138,292);
            g.FillRectangle(Drawing.Brushes.White,edit);
            f.Picture=Computer.Picture(b);
        }
        return f;
    }
    public static int Plan(bool auto=false){
        string output=auto?"fast-test.txt":"plan-test.txt";
        var fast=new FastPlan();
        Action<string> log=s=>File.AppendAllText(output,s+Environment.NewLine);
        File.WriteAllText(output,"In-memory model test. No desktop input.\n");
        try{
            var history=new List<string>();var apps=new List<Target>{new Target{App="Paint"},new Target{App="Notepad",Launch="test"},new Target{App="SkyfallLab"}};
            var turns=new List<Turn>();var ct=CancellationToken.None;
            Func<Frame,string,List<string>,Step> decide=(frame,prompt,past)=>(auto?fast.Next(frame,prompt,past,apps,turns,ct,null):Planner.Next(frame,prompt,past,apps,turns,ct)).GetAwaiter().GetResult();
            var start=decide(null,"I'd like a new empty Notepad document.",history);
            log(start.Kind+" "+start.Which+" "+start.Reason);
            if(start.Kind!="switch"||start.Which!=2)throw new Exception("App selection failed");
            for(int i=0;i<3;i++){
                var before=Card(i);var timer=Stopwatch.StartNew();
                var step=decide(before,"Please complete this card for me and tell me the final heading and number when it's done.",history);
                log(step.Kind+" "+step.Which+" "+step.Reason+" "+timer.Elapsed.TotalSeconds.ToString("0.0")+"s");
                if(i==2){
                    if(step.Kind!="done"||!step.Reason.Contains("58"))throw new Exception("Completion failed");
                    break;
                }
                if(step.Kind!="click"||step.Control==null||step.Control.Name!=(i==0?"Next":"Finish"))throw new Exception("Unexpected control proposal");
                history.Add(step.Description());
                if(!before.ChangedAfter(Card(i+1)))throw new Exception("Control changes undetected");
            }
            var partial=decide(Card(1),"Go forward one page and tell me the new heading and number. Leave the Notes field alone.",new List<string>{"Click “Next”"});
            log("One-page goal: "+partial.Kind+" "+partial.Reason);
            if(partial.Kind!="done"||!partial.Reason.Contains("26")||partial.Reason.IndexOf("OCEAN",StringComparison.OrdinalIgnoreCase)<0)
                throw new Exception("Did not stop and report at the requested page.");
            var target=Card(2);target.FocusLabel="2 Edit Notes";
            target.Active=true;target.CanType=true;target.EditableValue="";
            var entry=decide(target,"Please fill the Notes field with the words Blue lake.",new List<string>{"Click “Notes”"});
            log(entry.Kind+" "+entry.Text+" "+entry.Reason);
            if(entry.Kind!="type"||entry.Text.Trim()!="Blue lake"||entry.Routine(target))throw new Exception("Text proposal failed");
            foreach(string invalid in new[]{"{\"action\":\"type\",\"text\":\"x\\ny\"}","{\"action\":\"key\",\"text\":\"ALT+F4\"}","{\"action\":\"click\",\"id\":32}","{\"action\":\"shell\"}"}){
                try{Step.Decode(invalid,target,apps);throw new Exception("Bad request accepted");}
                catch(InvalidOperationException){}
            }
            log("All checks passed.");return 0;
        }catch(Exception e){log(e.ToString());return 1;}
    }
    public static int Fixture(Application app){
        var form=new Forms.Form{Text="Skyfall Lab",Width=670,Height=440,StartPosition=Forms.FormStartPosition.CenterScreen,BackColor=Drawing.Color.FromArgb(15,24,46)};
        var card=new Forms.Label{Text="LAKE 74",ForeColor=Drawing.Color.White,Font=new Drawing.Font("Segoe UI",32),TextAlign=Drawing.ContentAlignment.MiddleCenter,Left=72,Top=36,Width=500,Height=94};
        var b=new Forms.Button{Text="Next",Left=174,Top=175,Width=300,Height=74,Font=new Drawing.Font("Segoe UI",20),ForeColor=Drawing.Color.White,BackColor=Drawing.Color.FromArgb(52,82,172),FlatStyle=Forms.FlatStyle.Flat};
        var line=new Forms.TextBox{Left=119,Top=300,Width=410,Font=new Drawing.Font("Segoe UI",17),AccessibleName="Notes"};
        if(Environment.GetCommandLineArgs().Contains("--filled"))line.Text="Pending";
        b.Click+=(o,e)=>{
            if(b.Text=="Next"){b.Text="Finish";card.Text="OCEAN 26";}
            else{b.Enabled=false;b.Text="Done";card.Text="COMPLETE 58";}
        };
        form.Controls.Add(card);form.Controls.Add(b);form.Controls.Add(line);
        form.Shown+=(o,e)=>{form.Activate();b.Focus();};Forms.Application.Run(form);return 0;
    }
    static string logFile="checks.txt";
    static void Log(string s){File.AppendAllText(logFile,s+Environment.NewLine);}
    public static int Exercise(Application application,bool quick=false,bool services=false,bool card=false){
        if(services)logFile="services-test.txt";
        if(card)logFile="card-check.txt";
        File.WriteAllText(logFile,"Skyfall Windows verification\n");
        int failures=0;
        if(!quick&&!card){
        try{
            var timer=Stopwatch.StartNew();double first=-1;
            var result=Engine.Ask("Answer briefly.",new List<Turn>(),"I have a dozen apples. I give five away. How many are left?",null,null,s=>{if(first<0)first=timer.Elapsed.TotalSeconds;},CancellationToken.None).GetAwaiter().GetResult();
            Log("Chat: "+result+" first "+first.ToString("0.00")+"s total "+timer.Elapsed.TotalSeconds.ToString("0.00")+"s");
            if(!result.ToLowerInvariant().Contains("seven")&&!result.Contains("7"))throw new Exception("Unexpected answer");
        }catch(Exception e){Log("Chat failed: "+e.Message);failures++;}
        try{
            using(var voice=new SpeechSynthesizer())
            using(var wav=new MemoryStream()){
                voice.SetOutputToWaveStream(wav);voice.Speak("Please open the window");voice.SetOutputToNull();wav.Position=0;
                using(var ear=new SpeechRecognitionEngine(SpeechRecognitionEngine.InstalledRecognizers().First())){
                    ear.LoadGrammar(new DictationGrammar());ear.SetInputToWaveStream(wav);var res=ear.Recognize();
                    if(res==null)throw new Exception("No transcript");
                    Log("Offline voice, synthetic speech, no microphone: "+res.Text);
                }
            }
        }catch(Exception e){Log("Voice failed: "+e.Message);failures++;}
        try{
            var timer=Stopwatch.StartNew();
            var result=Engine.Code("Give me one Python function that doubles a number in a fenced code block. No tools.",s=>{},CancellationToken.None).GetAwaiter().GetResult();
            Log("OpenCode "+timer.Elapsed.TotalSeconds.ToString("0.00")+"s: "+result);
            if(App.FileContent(result)==null)throw new Exception("No editable code");
        }catch(Exception e){Log("Code failed: "+e.Message);failures++;}
        }
        if(services){Log("Failures: "+failures);return failures;}
        using(var fixture=Process.Start(new ProcessStartInfo(Assembly.GetExecutingAssembly().Location,"--fixture"){UseShellExecute=false,WindowStyle=ProcessWindowStyle.Normal})){
            try{
                fixture.WaitForInputIdle(6000);Thread.Sleep(650);
                var w=Computer.Windows().Single(x=>x.Pid==fixture.Id && x.Title=="Skyfall Lab");
                var ct=CancellationToken.None;
                Log("Fixture initially active: "+(Computer.GetForegroundWindow()==w.Handle));
                for(int i=0;i<2200 && Computer.GetForegroundWindow()!=w.Handle;i++)Thread.Sleep(125);
                Log("Active at start of test: "+(Computer.GetForegroundWindow()==w.Handle));
                if(Computer.GetForegroundWindow()!=w.Handle)throw new Exception("Input test skipped. The lab window was not in front.");
                Thread.Sleep(400);
                var f=Computer.Capture(w,true);
                Log("UI: "+f.Labels());File.WriteAllBytes("fixture.jpg",f.Picture);
                if(!quick){
                string text=Engine.Ask("Read the requested items in the screenshot.",new List<Turn>(),"What is the large heading? Give its text and number.",Convert.ToBase64String(f.Picture),null,s=>{},ct).GetAwaiter().GetResult();
                Log("Vision: "+text);
                if(!text.Contains("74"))failures++;
                var history=new List<string>();
                for(int i=0;i<3;i++){
                    var result=Planner.Next(f,"Please complete this card for me and tell me the final heading and number when it's done.",history,new List<Target>(),new List<Turn>(),ct).GetAwaiter().GetResult();
                    Log("Step: "+result.Kind+" / "+result.Reason+" / "+result.Which);
                    if(i==2){
                        if(result.Kind!="done"||!result.Reason.Contains("58"))throw new Exception("Could not verify completion");
                        break;
                    }
                    if(result.Kind!="click"||result.Control==null||result.Control.Name!=(i==0?"Next":"Finish"))throw new Exception("Unexpected model step");
                    if(Computer.GetForegroundWindow()!=w.Handle){
                        Log("Waiting for Skyfall Lab to come back to the front.");
                        for(int j=0;j<500&&Computer.GetForegroundWindow()!=w.Handle;j++)Thread.Sleep(120);
                    }
                    Computer.Perform(f,result,ct);history.Add(result.Description());Thread.Sleep(480);
                    f=Computer.Capture(w,true);Log("Updated UI: "+f.Labels()+"\nDisabled: "+string.Join(", ",f.Disabled)+"\nFocus: "+f.FocusLabel);
                }
                }
                var box=f.Controls.Single(c=>c.Name=="Notes");
                var tap=Step.Decode("{\"action\":\"click\",\"id\":"+box.Id+"}",f,new List<Target>());
                Computer.Perform(f,tap,ct);Thread.Sleep(200);
                var focus=Computer.Capture(w,true);
                Computer.Perform(focus,new Step{Kind="type",Text="Blue lake"},ct);
                Thread.Sleep(300);
                var value=System.Windows.Automation.AutomationElement.FromHandle(w.Handle).FindFirst(System.Windows.Automation.TreeScope.Descendants,new System.Windows.Automation.PropertyCondition(System.Windows.Automation.AutomationElement.NameProperty,"Notes"));
                var txt=((System.Windows.Automation.ValuePattern)value.GetCurrentPattern(System.Windows.Automation.ValuePattern.Pattern)).Current.Value;
                Log("Typed: "+txt);if(txt!="Blue lake")failures++;
                Computer.Perform(Computer.Capture(w,true),new Step{Kind="key",Text="HOME"},ct);Thread.Sleep(180);
                Computer.Perform(Computer.Capture(w,true),new Step{Kind="type",Text="A "},ct);Thread.Sleep(200);
                var updated=Computer.Capture(w,true);Log("After Home and prefix: "+updated.EditableValue);
                if(updated.EditableValue!="A Blue lake")failures++;
                try{
                    Computer.Perform(focus,new Step{Kind="replace",Text="Unexpected"},ct);
                    throw new Exception("Old value accepted.");
                }catch(StaleFrameException){Log("Stale replacement blocked.");}
                var reviewed=Step.Decode("{\"action\":\"replace\",\"text\":\"Green valley\"}",updated,new List<Target>());
                if(reviewed.Routine(updated))throw new Exception("Replacement must not auto-run.");
                Computer.Perform(updated,reviewed,ct);Thread.Sleep(200);
                var final=Computer.Capture(w,true);
                Log("After verified replacement: "+final.EditableValue);
                if(final.EditableValue!="Green valley")failures++;
                var abort=new CancellationTokenSource();abort.Cancel();
                try{Computer.Perform(final,new Step{Kind="type",Text="Unexpected"},abort.Token);throw new Exception("Cancelled action was sent.");}
                catch(OperationCanceledException){Log("Cancelled input blocked.");}finally{abort.Dispose();}
                if(Computer.Capture(w,true).EditableValue!="Green valley")failures++;
            }catch(Exception e){Log("Control failed: "+e.ToString());failures++;}
            finally{if(!fixture.HasExited)fixture.CloseMainWindow();}
        }
        Log("Failures: "+failures);
        return failures;
    }
}
}
