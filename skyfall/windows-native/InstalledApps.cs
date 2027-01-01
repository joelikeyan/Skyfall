using System;
using System.Diagnostics;
using System.Linq;
using System.Runtime.InteropServices;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading;
using System.Threading.Tasks;

namespace Skyfall {
// Resolve an explicit display name locally. A request can never supply an
// executable, shortcut, activation ID, URI or command-line arguments.
static partial class WindowsApps {
    const RegexOptions IgnoreCase=RegexOptions.IgnoreCase|RegexOptions.CultureInvariant;
    static readonly Regex LocalCommand=new Regex(
        @"^(?:(?:hey )?skyfall[, ]+)?(?:(?:can|could|would|will) you )?(?:please )?(?:go ahead and )?"+
        @"(?:install|download|open|launch|start|play) (?:the (?:app|game) )?(?<name>.+?)(?: for me| please)?[?!.]?$",IgnoreCase);
    static readonly Regex Exclude=new Regex(@"\b(?:powershell|shell|terminal|wsl|cmd|console|command|prompt|admin|password|credentials?|passkey|authenticator|wallet|security|privacy|settings|registry|installer|uninstaller|setup|update|browser|run|banking|remote|do not|don['’]t|without|never|stop|instead|before|after|only|then|and (?:open|play|launch|start|install|download))\b",IgnoreCase);
    internal static string RequestedName(string goal){
        if(string.IsNullOrWhiteSpace(goal)||goal.Length>200||goal.Any(char.IsControl))return null;
        var match=LocalCommand.Match(XboxRequest.Normalize(goal));
        if(!match.Success)return null;
        string name=match.Groups["name"].Value.Trim('"','“','”').Trim();
        if(name.Length>90||!Regex.IsMatch(name,@"\A[\p{L}\p{N}][\p{L}\p{N}\p{M} &'’()+\-]*\z")||Exclude.IsMatch(name))return null;
        return name;
    }
    internal static bool PackageEntry(string id){
        return !string.IsNullOrEmpty(id)&&id.Length<=180&&
            Regex.IsMatch(id,@"\A[a-zA-Z0-9.-]{3,50}_[0-9a-zA-Z]{13}![a-zA-Z0-9.-]{1,80}\z")&&
            !Regex.IsMatch(id,@"terminal|powershell|ubuntu|commandprompt|windowssecurity|sechealth|credential|password|authenticator|installer|settings|shellhost|remoteDesktop",IgnoreCase);
    }
    static void Release(object value){
        if(value!=null&&Marshal.IsComObject(value))Marshal.ReleaseComObject(value);
    }
    internal static string InstalledId(string name,CancellationToken token){
        if(string.IsNullOrWhiteSpace(name)||Exclude.IsMatch(name))return null;
        dynamic shell=null,folder=null,items=null;
        try{
            shell=Activator.CreateInstance(Type.GetTypeFromProgID("Shell.Application",true));
            folder=shell.NameSpace("shell:AppsFolder");
            if(folder==null)throw new InvalidOperationException("I couldn’t check installed apps. I didn’t request an installation.");
            items=folder.Items();
            string match=null;
            int count=items.Count;
            for(int i=0;i<count;i++){
                token.ThrowIfCancellationRequested();
                dynamic item=items.Item(i);
                if(item==null)continue;
                try{
                    string label=item.Name;
                    if(!Equal(label,name))continue;
                    string id=item.Path;
                    if(!PackageEntry(id)||!Installed(id.Split('!')[0]))
                        throw new InvalidOperationException("Windows already lists "+name+" but I couldn’t verify its launcher. I didn’t request another copy.");
                    if(match!=null&&!Equal(match,id))throw new InvalidOperationException("Several apps have that name. Please specify which one to open.");
                    match=id;
                }finally{Release((object)item);}
            }
            return match;
        }finally{Release((object)items);Release((object)folder);Release((object)shell);}
    }
    internal static uint OpenInstalled(string name,string id,IntPtr owner,PointerLease pointer,CancellationToken token){
        if(!PackageEntry(id)||InstalledId(name,token)!=id)
            throw new InvalidOperationException("The installed app changed. I stopped.");
        if(Computer.GetForegroundWindow()!=owner||Computer.InputHeld())throw new InvalidOperationException("Focus changed. I stopped before opening the app.");
        pointer.Check(token);
        return ActivateId(id);
    }
    internal static bool MatchingPackage(Target window,string id){
        if(window==null||!PackageEntry(id))return false;
        var process=OpenProcess(0x1000,false,window.ContentPid==0?window.Pid:window.ContentPid);
        if(process==IntPtr.Zero)return false;
        try{
            uint size=256;var family=new StringBuilder((int)size);
            return GetPackageFamilyName(process,ref size,family)==0&&Equal(id.Split('!')[0],family.ToString());
        }finally{CloseHandle(process);}
    }
}
// A splash window can disappear while the main window is being created.
// Require a stable identity and give the handoff time to finish. This state
// tracks window metadata only. It never sends input or captures a game.
sealed class LaunchWatch {
    internal const int ObserveMs=120000;
    internal Target Current;
    internal long FirstSeen=-1;
    long stableSince=-1,missingSince=-1;
    internal bool Closed(long now){return missingSince>=0&&now-missingSince>=8000;}
    internal bool Stable(long now){return stableSince>=0&&now-stableSince>=2500;}
    internal void See(Target seen,long now){
        if(seen==null){
            stableSince=-1;
            if(FirstSeen>=0&&missingSince<0)missingSince=now;
        }else{
            if(FirstSeen<0)FirstSeen=now;
            if(!WindowsApps.SameWindow(Current,seen))stableSince=now;
            missingSince=-1;
        }
        Current=seen;
    }
}
partial class App {
    LaunchWatch launchWatch;
    async Task PrepareLaunch(Target source,string name,CancellationToken token){
        AppStep(source,"Checking memory",name,true);
        if(await Task.Run(()=>Engine.ReleasePreset(token),token))
            AddBubble("action","Released Skyfall’s cached Qwen model to make room for "+name+".");
        token.ThrowIfCancellationRequested();
    }
    async Task<string> ShowRunning(Target running,Target source,CancellationToken token){
        if((!Auto||control.Pointer.ReviewNeeded)&&!await Confirm("Bring "+running.Title+" forward?","Show app",token))
            return "Left the existing window in place.";
        AppStep(source,"Switching windows",running.Title);
        var pointer=control.Pointer;
        await Task.Run(()=>Computer.ShowRunning(running,source,pointer,token),token);
        control.Dispose();gameInFront=leaveAppInFront=true;
        XboxProgress("Switch to the running copy of "+running.Title);
        return running.Title+" was already running. I brought it forward.";
    }
    async Task<string> OpenInstalled(string name,string id,CancellationToken token,Target source=null){
        var running=Computer.GameWindow(name,id,0,true);
        if(running!=null)return await ShowRunning(running,source,token);
        if((!Auto||control.Pointer.ReviewNeeded)&&!await Confirm(name+" is already installed. Open it?","Open app",token))
            return "Left "+name+" closed.";
        if(source!=null&&Computer.GetForegroundWindow()!=source.Handle){
            Phase(source,"Returning to Xbox");
            await Task.Run(()=>Computer.OpenXbox(source,token),token);
        }
        await PrepareLaunch(source,name,token);
        AppStep(source,"Opening installed app",name);
        var pointer=control.Pointer;
        uint pid=await XboxStage(ct=>WindowsApps.OpenInstalled(name,id,source==null?hwnd:source.Handle,pointer,ct),12000,token);
        leaveAppInFront=true;
        XboxProgress(name+" is already installed. Open it.");
        SetStatus("Waiting for "+name+"…");
        return await WaitForApp(name,id,pid,token);
    }
    async Task<string> WaitForApp(string name,string id,uint pid,CancellationToken token){
        control.Observing("Opening "+name);
        var watch=new LaunchWatch();
        var clock=Stopwatch.StartNew();
        while(clock.ElapsedMilliseconds<75000){
            await Task.Delay(500,token);
            var seen=await Task.Run(()=>Computer.GameWindow(name,id,pid),token);
            long now=clock.ElapsedMilliseconds;
            watch.See(seen,now);
            if(seen!=null)control.Dispose();
            if(watch.Closed(now))return name+" opened and then disappeared during startup. I didn't retry.";
            if(watch.Stable(now)){
                gameInFront=!win.IsActive;
                launchWatch=watch;
                CheckStartupWindow(watch,clock,name,id,pid);
                return "The "+name+" window opened. It may still be loading.";
            }
            SetStatus((seen==null?"Waiting for ":"Checking ")+name+"  ·  "+(now/1000)+" s");
        }
        return "I requested "+name+" once but couldn’t verify its window. Check for a startup prompt.";
    }
    // Stay responsive to a new request during a slow startup. A new task,
    // new conversation or app exit retires this check. No automatic retries.
    async void CheckStartupWindow(LaunchWatch watch,Stopwatch clock,string name,string id,uint pid){
        try{
            while(clock.ElapsedMilliseconds-watch.FirstSeen<LaunchWatch.ObserveMs){
                await Task.Delay(2000);
                if(closing||watch!=launchWatch)return;
                var current=watch.Current;
                var seen=await Task.Run(()=>Computer.StillOpen(current)?current:Computer.GameWindow(name,id,pid,true));
                if(closing||watch!=launchWatch)return;
                watch.See(seen,clock.ElapsedMilliseconds);
                if(!watch.Closed(clock.ElapsedMilliseconds))continue;
                string status="I lost sight of the "+name+" window after launch. I didn’t start another copy.";
                if(!Busy&&!hearing&&latest!=null&&latest.StartsWith("The "+name+" window opened.",StringComparison.Ordinal)){
                    gameInFront=false;
                    Reply(status);AddBubble("assistant",status);RefreshBar();
                    thread.turns.Add(new Turn("assistant",status));
                }
                Record("Skyfall",status);
                break;
            }
        }catch(InvalidOperationException){}catch(System.ComponentModel.Win32Exception){}
        finally{if(launchWatch==watch)launchWatch=null;}
    }
}
}
