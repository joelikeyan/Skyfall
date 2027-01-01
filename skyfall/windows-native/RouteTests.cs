using System;
using System.IO;
using System.Linq;
using System.Threading;
using System.Collections.Generic;

namespace Skyfall {
// All inputs are invented. No windows are opened or operated by this suite.
static class RouteTests {
    const string Report="route-check.txt";
    static void Check(bool ok,string test){
        File.AppendAllText(Report,(ok?"PASS ":"FAIL ")+test+"\n");
        if(!ok)throw new Exception(test);
    }
    static Frame Form(string text,bool previous=false){
        var f=Tests.Card(0);f.Active=true;
        f.Window.Handle=(IntPtr)234;f.Window.Pid=101;f.Captions[0]=text;
        if(previous)f.Controls[0].Name="Previous";
        return f;
    }
    static Step Propose(FastPlan plan,Frame f,string goal,List<string> moves,List<Target> apps=null,string carry=null){
        return plan.Next(f,goal,moves,apps??new List<Target>(),new List<Turn>(),CancellationToken.None,carry).GetAwaiter().GetResult();
    }
    static void Pages(){
        var plan=new FastPlan();var moves=new List<string>();
        const string goal="Please take me two pages ahead and read out the heading when we arrive.";
        foreach(var label in new[]{"Spring 32","Summer 11"}){
            var step=Propose(plan,Form(label),goal,moves);
            Check(step.Kind=="click"&&step.Control!=null&&step.Control.Name=="Next","Advance from "+label);
            moves.Add(step.Description());
        }
        var done=Propose(plan,Form("Autumn 72"),goal,moves);
        Check(done.Kind=="done"&&done.Reason.Contains("72")&&plan.Decisions==1,"Two-page request stops using fresh evidence");
        plan=new FastPlan();moves.Clear();
        const string back="Go back a page and read its title and number.";
        var prev=Propose(plan,Form("Moon 24",true),back,moves);
        Check(prev.Kind=="click"&&prev.Control!=null&&prev.Control.Name=="Previous","Alternate wording and previous direction");
        moves.Add(prev.Description());
        var same=Propose(plan,Form("Moon 24",true),back,moves);
        Check(same.Kind=="ask","Unchanged heading pauses instead of guessing");
        var read=Propose(new FastPlan(),Form("Waves 39"),"Read the current heading and number without moving on.",new List<string>());
        Check(read.Kind=="done"&&read.Reason.Contains("39"),"Read-only question sends no action");
    }
    static void Fill(bool focusMoves,bool followUp=false){
        var plan=new FastPlan();var moves=new List<string>();
        string goal=followUp?"Now put the words Amber sunset in the empty Notes field and leave the page alone.":
            "Could you put the words Amber sunset into the Notes field for me?";
        var f=Form(followUp?"OCEAN 26":"Summary");
        if(followUp)f.Controls[0].Name="Finish";
        var prior=followUp?new List<Turn>{new Turn("user","Go forward one page and tell me the new heading and number. Leave the Notes field alone."),new Turn("assistant","The new heading is OCEAN 26.")}:new List<Turn>();
        Func<Frame,Step> decide=frame=>plan.Next(frame,goal,moves,new List<Target>(),prior,CancellationToken.None,null).GetAwaiter().GetResult();
        var next=decide(f);
        Check(next.Kind=="click"&&next.Control!=null&&next.Control.Name=="Notes","Focus named Notes control");
        moves.Add(next.Description());
        f=Form(followUp?"OCEAN 26":"Summary");f.CanType=true;f.Focused="editor";f.EditableValue="";
        if(followUp)f.Controls[0].Name="Finish";
        f.FocusLabel=focusMoves?"Other":f.Controls[1].Describe();
        var typing=decide(f);
        if(focusMoves){Check(typing.Kind=="ask","Wrong focus stops before input");return;}
        Check(typing.Kind=="type"&&typing.Text=="Amber sunset"&&ActionPolicy.Routine(typing,f,goal),"Only explicit text in verified blank field");
        moves.Add(typing.Description());f.EditableValue=typing.Text;
        var done=decide(f);
        Check(done.Kind=="done"&&done.Reason.Contains("Amber sunset")&&plan.Decisions==1,"Verified field readback ends the task");
    }
    static void MoreActions(){
        Check(!Planner.HasFurtherRequest("Enter Hello","Hello","Click Finish"),"Reject invented extra action");
        Check(!Planner.HasFurtherRequest("Type Click Finish","Click Finish","Click Finish"),"Literal text does not authorize another step");
        Check(!Planner.HasFurtherRequest("Enter blue, do not click Next","blue","click Next"),"A quote cannot remove a negation");
        Check(!Planner.HasFurtherRequest("Enter blue in the field","blue","Enter blue"),"Entry itself is not a further action");
        Check(!Planner.NeedsMoreAfterEntry("Put Amber sunset in Notes and leave the page alone.","Amber sunset",CancellationToken.None).GetAwaiter().GetResult(),"Stop on exact entry without another requested action");
        Check(Planner.NeedsMoreAfterEntry("Enter Blue lake in Notes, then click Next.","Blue lake",CancellationToken.None).GetAwaiter().GetResult(),"Preserve an explicitly requested next step");
        Check(!Planner.NeedsMoreAfterEntry("Type Red moon in the Notes field.","Red moon",CancellationToken.None).GetAwaiter().GetResult(),"Plain entry is complete after readback");
        Check(!Planner.NeedsMoreAfterEntry("Please write Yellow hill in the field and tell me when it's there.","Yellow hill",CancellationToken.None).GetAwaiter().GetResult(),"Reporting an entry requires no further action");
    }
    static void Calculator(){
        var plan=new FastPlan();var moves=new List<string>();
        var pad=Form("Calculator");pad.Window.App=pad.Window.Title=pad.Title="Calculator";pad.Window.IsCalculator=true;
        pad.Readout="Display is 0";pad.Controls.Clear();
        foreach(var name in new[]{"One","Two","Minus","Five","Equals"})
            pad.Controls.Add(new ControlInfo{Role="Button",Name=name,Id=pad.Controls.Count+1,Box=new System.Drawing.Rectangle(10,10,30,30)});
        const string goal="Use the Calculator to subtract 5 from 12 and give me the answer.";
        string[] displays={"1","12","12","5","7"};
        int i=0;
        foreach(var label in new[]{"One","Two","Minus","Five","Equals"}){
            var step=Propose(plan,pad,goal,moves);
            Check(step.Kind=="click"&&step.Control!=null&&step.Control.Name==label,"Re-ground "+label);
            moves.Add(step.Description());pad.Readout="Display is "+displays[i++];
            Check(plan.ExpectsResult&&plan.CheckResult(pad),"Validate "+pad.Readout);
        }
        var done=Propose(plan,pad,goal,moves);
        Check(done.Kind=="done"&&done.Reason.Contains("7")&&plan.Decisions==1,"Report the final Calculator display from one model plan");
        var read=Propose(new FastPlan(),pad,"What number is currently on the Calculator display?",new List<string>());
        Check(read.Kind=="done"&&read.Reason.Contains("7"),"Read-only Calculator question does not alter the display");
    }
    public static int Run(){
        File.WriteAllText(Report,"Local model, in-memory forms, no desktop input.\n");
        int failed=0;
        foreach(Action scenario in new Action[]{MoreActions,Pages,()=>Fill(false),()=>Fill(true),()=>Fill(false,true),Calculator}){
            try{scenario();}catch(Exception e){failed++;File.AppendAllText(Report,"Scenario stopped: "+e.Message+"\n");}
        }
        File.AppendAllText(Report,"Failed scenarios: "+failed+"\n");
        return failed;
    }
}
}
