using System;
using System.Linq;
using System.Collections.Generic;
using System.Text.RegularExpressions;
using System.Threading;
using System.Threading.Tasks;

namespace Skyfall {
// One model interpretation, several independently verified steps. This is a
// per-request plan, never a recording of coordinates, window contents or keys.
sealed partial class FastPlan {
    sealed class Route {
        internal string Goal,Intent,Field,Value;
        internal Target Destination;
        internal Frame Source,Editor;
        internal ControlInfo Control;
        internal bool Switching,Typing;
    }
    Route route;
    internal bool VerifyingField{get{return route!=null&&route.Typing;}}
    internal bool VerifiedNumber(Frame source,Target destination,string value,string request){
        return route!=null&&route.Intent=="arithmetic_and_copy"&&route.Switching&&!route.Typing&&
            route.Goal==request&&Named(request,route.Field)&&Named(request,destination.App)&&
            source!=null&&source.Active&&ActionPolicy.Calculator(source.Window)&&
            !ExpectsResult&&Batches==1&&value==route.Value&&ReadDisplay(source)==value&&
            Regex.IsMatch(value??"", @"^-?[0-9]{1,12}$")&&SameTarget(route.Destination,destination)&&
            ActionPolicy.LocalPanel(destination,destination.Title);
    }
    static bool SameTarget(Target a,Target b){
        return a!=null&&b!=null&&a.Handle!=IntPtr.Zero&&a.Handle==b.Handle&&a.Pid==b.Pid&&a.App==b.App&&
            a.ContentHandle==b.ContentHandle&&a.ContentPid==b.ContentPid&&a.Title==b.Title;
    }
    static bool Named(string goal,string name){
        return !string.IsNullOrWhiteSpace(name)&&Regex.IsMatch(goal,@"(?<![\p{L}\p{N}])"+Regex.Escape(name)+@"(?![\p{L}\p{N}])",RegexOptions.IgnoreCase);
    }
    static Step Pause(string reason){return new Step{Kind="ask",Reason=reason};}
    static Step Answer(string reason){return new Step{Kind="done",Reason=reason};}
    async Task<Step> RouteCalculator(Frame frame,string goal,List<Target> apps,CancellationToken token){
        if(goal.Contains("\n")||goal.Length>800)return null;
        Target calc=null;
        if(frame==null){
            var matches=apps.Where(t=>ActionPolicy.MaySwitch(goal,t,apps)).ToList();
            if(matches.Count!=1)return null;
            calc=matches[0];
        }else if(!frame.Active||!ActionPolicy.Calculator(frame.Window))return null;
        var schema=new{type="object",additionalProperties=false,properties=new{
            intent=new{type="string",@enum=new[]{"arithmetic","arithmetic_and_copy","just_open","read_only","other"}},
            expression=new{type="string",maxLength=24},field=new{type="string",maxLength=45}},
            required=new[]{"intent","expression","field"}};
        var raw=await Engine.Ask("Extract the user's request for Windows Calculator. arithmetic is one binary calculation (optionally report the result). arithmetic_and_copy is one calculation followed by copying just its result into a named field of a named app. Reporting completion is fine. expression must contain only the two input operands and an ASCII operator such as 13*8 or 12+4, no equals sign or answer. field is the exact field label in the request, empty unless copying. just_open is only to open Calculator. read_only asks only for the current displayed number. Use other for negations, questions about how, extra tasks, chained operations or ambiguity.",
            new List<Turn>(),goal,null,schema,s=>{},token);
        var m=Engine.Parse(raw);
        string intent=Engine.Get(m,"intent"),expression=Engine.Get(m,"expression"),field=Engine.Get(m,"field").Trim();
        var plan=new Route{Goal=goal,Intent=intent};
        if(intent=="arithmetic"||intent=="arithmetic_and_copy"){
            expression=expression.Replace(" ","").Replace("×","*").Replace("÷","/").TrimEnd('=');
            if(!Regex.IsMatch(expression,@"^[0-9]{1,5}[-+*/][0-9]{1,5}$")||expression.Length>9)return null;
            // Reject changed or fabricated numeric operands when the request contains digits.
            var operands=Regex.Matches(expression,@"[0-9]+").Cast<Match>().Select(x=>x.Value).ToList();
            var numeric=Regex.Matches(goal,@"[0-9]+").Cast<Match>().Select(x=>x.Value).ToList();
            if(numeric.Count>0&&!numeric.OrderBy(x=>x).SequenceEqual(operands.OrderBy(x=>x)))return null;
            if(intent=="arithmetic_and_copy"){
                var candidates=apps.Where(t=>t.Launch==null&&t.Handle!=IntPtr.Zero&&!ActionPolicy.Calculator(t)&&Named(goal,t.App)).ToList();
                if(candidates.Count!=1||Computer.RunningCopies(apps,candidates[0].App)!=1||!Named(goal,field))return null;
                plan.Destination=candidates[0];plan.Field=field;
            }
            requestedCalculation=expression;
        }else if(intent!="just_open"&&intent!="read_only")return null;
        route=plan;
        if(frame!=null)return ContinueRoute(frame,goal,apps,null);
        return Step.Decode(Engine.Stringify(new{action="switch",id=apps.IndexOf(calc)+1}),null,apps);
    }
    Step ContinueRoute(Frame f,string goal,List<Target> apps,string carry){
        if(route==null)return null;
        var plan=route;
        if(plan.Goal!=goal||f==null||!f.Active){Clear();return Pause("I paused because the active task changed.");}
        if(plan.Switching){
            if(plan.Intent=="fill")carry=plan.Value;
            if(!SameTarget(f.Window,plan.Destination)||f.Title!=plan.Destination.Title||carry!=plan.Value)
                return Pause("The destination changed. I stopped before continuing.");
            if(plan.Typing){
                route=null;
                if(SamePanel(plan.Editor,f)&&f.Focused==plan.Editor.Focused&&f.EditableValue==carry&&f.FocusLabel==plan.Editor.FocusLabel)
                    return Answer("I entered "+carry+" in "+plan.Control.Name+" and verified it.");
                return Pause("Please check the field. I couldn’t verify the new value.");
            }
            if(!ActionPolicy.HasLabels(f)){route=null;return null;}
            var fields=f.Controls.Where(c=>c.Role=="Edit"&&c.Name.Equals(plan.Field,StringComparison.OrdinalIgnoreCase)).ToList();
            if(fields.Count!=1){route=null;return null;}
            var field=fields[0];
            if(plan.Control!=null&&(!SamePanel(plan.Editor,f)||plan.Control.Box!=field.Box||
                !plan.Editor.Captions.SequenceEqual(f.Captions)||f.FocusLabel!=field.Describe()))
                return Pause("The field changed before typing. Check which field is active.");
            plan.Control=field;plan.Editor=f;
            if(f.FocusLabel!=field.Describe()){
                var click=Step.Decode(Engine.Stringify(new{action="click",id=field.Id}),f,apps);
                if(ActionPolicy.Routine(click,f,goal,carry))return click;
            }else if(f.EditableValue==""){
                var entry=Step.Decode(Engine.Stringify(new{action="type",text=carry}),f,apps);
                if(ActionPolicy.Routine(entry,f,goal,plan.Intent=="fill"?null:carry)){plan.Typing=true;return entry;}
            }
            // Normal planner and review handle populated, ambiguous or unsupported fields.
            route=null;return null;
        }
        if(!ActionPolicy.Calculator(f.Window)){Clear();return Pause("I couldn’t verify the Calculator window.");}
        if(plan.Intent=="just_open"){route=null;return Answer("Calculator is open.");}
        if(plan.Intent=="read_only"){
            route=null;string number=ReadDisplay(f);return number==null?null:Answer("Calculator shows "+number+".");
        }
        if(requestedCalculation!=null){
            string expression=requestedCalculation;requestedCalculation=null;
            if(!Schedule(f,expression)){route=null;return null;}
            plan.Source=f;
            return Pending(f);
        }
        if(!SamePanel(plan.Source,f))return Pause("The Calculator window changed. Please check the display.");
        if(upcoming.Count!=0)return Pending(f);
        string value=ReadDisplay(f);
        if(ExpectsResult||value==null)return Pause("I couldn’t confirm the result in Calculator.");
        if(plan.Destination==null){route=null;return Answer("The result is "+value+".");}
        var destination=apps.FirstOrDefault(t=>SameTarget(t,plan.Destination));
        if(destination==null||Computer.RunningCopies(apps,destination.App)!=1)
            return Pause("The result is "+value+". Choose the destination window again.");
        plan.Value=value;plan.Switching=true;
        // Run verifies the number, both windows and the original request again.
        return Step.Decode(Engine.Stringify(new{action="switch",id=apps.IndexOf(destination)+1,text=value}),f,apps);
    }
}
}
