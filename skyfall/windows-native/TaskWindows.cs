using System;
using System.Collections.Generic;
using System.Linq;
using System.Text.RegularExpressions;

namespace Skyfall {
// Every Send gets a new set. Grants come only from the user's current message,
// a window selection or the review surface. Text on screen cannot grant access.
sealed class TaskWindows {
    const RegexOptions Ignore=RegexOptions.IgnoreCase|RegexOptions.CultureInvariant;
    const string Products=@"xbox(?:\s+app)?|(?:windows\s+)?(?:calculator|calc)|(?:file\s+|windows\s+)?explorer|notepad|(?:microsoft\s+|ms\s+)?paint|(?:microsoft\s+)?edge";
    static readonly Regex First=new Regex(
        @"^\s*(?:hey\s+skyfall[,\s]+)?(?:(?:can|could|would|will)\s+you\s+)?(?:please\s+)?"+
        @"(?:(?:open(?:\s+up)?|launch|start|bring\s+up|go\s+(?:to|into)|switch\s+to|use|show\s+me|pull\s+up|head\s+to|navigate\s+to)\s+)?"+
        @"(?:(?:my|the)\s+)?(?<name>"+Products+@")(?:\s+(?:application|app))?(?<tail>$|[\s,.:;!?].*)$",Ignore);
    static readonly Regex Another=new Regex(@"\b("+Products+@")\b",Ignore);
    static readonly Regex Transfer=new Regex(@"\b(copy|paste|take|move|put|place|insert|type|carry|write|enter|fill|transfer|bring|replace|add|record|use (?:that|this|the result))\b",Ignore);
    readonly List<Target> allowed=new List<Target>();
    internal int Count{get{return allowed.Count;}}
    internal void Forget(){allowed.Clear();}
    readonly HashSet<IntPtr> visited=new HashSet<IntPtr>();
    readonly HashSet<string> launched=new HashSet<string>(StringComparer.OrdinalIgnoreCase);
    internal readonly string Product,Tail,LaunchTitle;
    internal readonly bool JustOpen,SingleApp,CanTransfer,Acquire;
    static string Canonical(string text){
        string s=text.ToLowerInvariant();
        return s.Contains("xbox")?"Xbox":s.Contains("calc")?"Calculator":s.Contains("explorer")?"File Explorer":
               s.Contains("notepad")?"Notepad":s.Contains("paint")?"Paint":"Microsoft Edge";
    }
    internal TaskWindows(string goal,string recentGame=null){
        string prompt=XboxRequest.Normalize(goal.Trim());
        CanTransfer=Transfer.IsMatch(prompt);
        if(prompt.Length>1200||prompt.Contains("\n"))return;
        LaunchTitle=XboxRequest.LaunchTitle(prompt,recentGame,out Acquire);
        if(LaunchTitle!=null){Product="Xbox";SingleApp=true;return;}
        var installed=Regex.Match(prompt,@"^(?:(?:can|could|would|will) you )?(?:please )?(?:install|download) (?:the )?(?<name>"+Products+@")(?: app)?(?: for me| please)?[.?!]?$",Ignore);
        if(installed.Success){
            Product=Canonical(installed.Groups["name"].Value);SingleApp=JustOpen=true;return;
        }
        string lookup=XboxRequest.Lookup(prompt);
        if(lookup!=null){Product="Xbox";Tail=lookup;SingleApp=true;return;}
        prompt=Regex.Replace(prompt,@"^(?:go ahead and (?:have skyfall )?|have skyfall )(?=(?:open|launch|use|go to|switch to) (?:the |my )?xbox\b)","",Ignore);
        var match=First.Match(prompt);
        if(!match.Success)return;
        string tail=match.Groups["tail"].Value.Trim();
        JustOpen=Regex.IsMatch(tail,@"^[\s,.!?]*(?:(?:for me|please|now)[\s,.!?]*)?$",Ignore);
        if(!JustOpen&&!Regex.IsMatch(tail,@"^(?:[,;]|[.:]\s|\b(?:and|then|to|so|for|on|in|with)\b)",Ignore))return;
        // A sentence that merely mentions a product is not an instruction to open it.
        if(!JustOpen&&!Regex.IsMatch(prompt.Substring(0,match.Groups["name"].Index),@"\b(?:open|launch|start|bring|go|switch|use|show|pull|head|navigate)\b",Ignore))return;
        if(Regex.IsMatch(tail,@"\b(?:instead of|without opening|do not open|don't open|not the app)\b",Ignore))return;
        Product=Canonical(match.Groups["name"].Value);
        Tail=tail;
        SingleApp=JustOpen||(!Transfer.IsMatch(tail)&&!Another.Matches(tail).Cast<Match>().Any(m=>Canonical(m.Value)!=Product)&&
            !Regex.IsMatch(tail,@"\b(?:another (app|window)|switch to|open (?:up )?(?:the |my )?[\w-]+ app)\b",Ignore));
    }
    internal bool AlreadyThere(Frame current){return current!=null&&Product!=null&&current.Window.Product==Product;}
    internal static bool LocalRoute(string prompt,string recentGame){
        var request=new TaskWindows(prompt,recentGame);
        return request.JustOpen||XboxRequest.Literal(request)!=null||
            (request.Product==null&&WindowsApps.RequestedName(prompt)!=null);
    }
    internal string LocalName(string goal){
        var name=WindowsApps.RequestedName(goal);
        if(Product==null)return name;
        return LaunchTitle!=null&&!Regex.IsMatch(goal,@"\bxbox\b",Ignore)&&XboxCatalog.Title(name,LaunchTitle)?name:null;
    }
    internal Step FirstStep(List<Target> choices,bool useCalculatorPlan){
        if(Product==null)return null;
        var running=choices.Where(x=>x.Product==Product&&x.Launch==null).ToList();
        if(running.Count>1)return new Step{Kind="ask",Reason="Several "+Product+" windows are open. Select the one to use."};
        var chosen=running.FirstOrDefault()??choices.FirstOrDefault(x=>x.Product==Product&&x.Launch!=null);
        if(chosen==null)return new Step{Kind="ask",Reason="I couldn’t find "+Product+". Open it and select its window. I won’t substitute another app."};
        if(Product=="Calculator"&&!JustOpen&&useCalculatorPlan)return null;
        return new Step{Kind="switch",Destination=chosen};
    }
    internal void Narrow(List<Target> choices,Frame current){
        if(Product==null||!SingleApp)return;
        if(AlreadyThere(current)){choices.Clear();return;}
        choices.RemoveAll(x=>x.Product!=Product);
    }
    internal bool Named(Target t,List<Target> choices){
        if(Product==null||t==null||Product!=t.Product)return false;
        var running=choices.Where(x=>x.Product==Product&&x.Launch==null).ToList();
        return t.Launch!=null?running.Count==0&&choices.Contains(t):running.Count==1&&WindowsApps.SameWindow(t,running[0]);
    }
    internal void Grant(Frame f){
        if(f==null||f.Window==null||f.Window.Handle==IntPtr.Zero)return;
        var w=f.Window;
        allowed.RemoveAll(x=>x.Handle==w.Handle);
        allowed.Add(new Target{App=w.App,Product=w.Product,Handle=w.Handle,Pid=w.Pid,ContentPid=w.ContentPid,ContentHandle=w.ContentHandle,Title=f.Title});
    }
    internal bool Known(Target t){
        return t!=null&&t.Launch==null&&allowed.Any(w=>WindowsApps.SameWindow(w,t)&&w.Title==t.Title);
    }
    internal bool Visit(Target destination){
        return destination.Launch==null?visited.Add(destination.Handle):launched.Add(destination.Product??destination.App);
    }
    internal void Progress(){visited.Clear();launched.Clear();}
    internal string Carry(Frame source,string proposed,Target destination){
        string value=(proposed??"").Trim();
        if(source==null||!CanTransfer||value.Length==0)return "";
        if(value.Equals(destination.App,StringComparison.OrdinalIgnoreCase)||value.Equals(destination.App+" app",StringComparison.OrdinalIgnoreCase))return "";
        return value;
    }
}
}
