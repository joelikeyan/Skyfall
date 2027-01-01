using System;
using System.IO;
using System.Text;
using System.Linq;
using System.Collections.Generic;
using System.Runtime.InteropServices;
using System.Text.RegularExpressions;

namespace Skyfall {
// The planner can only return an index into the local catalog. A title, model
// string, URI or search result is never used as a launch path or an argument.
static partial class WindowsApps {
    internal const string XboxFamily="Microsoft.GamingApp_8wekyb3d8bbwe";
    internal const string XboxId=XboxFamily+"!Microsoft.Xbox.App";
    const string PaintFamily="Microsoft.Paint_8wekyb3d8bbwe";
    internal const string PaintId=PaintFamily+"!App";
    static readonly string System32=Environment.SystemDirectory;
    static readonly string Windows=Environment.GetFolderPath(Environment.SpecialFolder.Windows);
    static readonly string[] EdgePaths=new[]{Environment.SpecialFolder.ProgramFilesX86,Environment.SpecialFolder.ProgramFiles}
        .Select(Environment.GetFolderPath).Where(p=>!string.IsNullOrEmpty(p))
        .Select(p=>Path.Combine(p,@"Microsoft\Edge\Application\msedge.exe")).ToArray();
    static readonly Dictionary<string,string> Files=new Dictionary<string,string>{
        {"Notepad",Path.Combine(System32,"notepad.exe")},{"Calculator",Path.Combine(System32,"calc.exe")},
        {"Paint",Path.Combine(System32,"mspaint.exe")},{"File Explorer",Path.Combine(Windows,"explorer.exe")}
    };
    [DllImport("kernel32",CharSet=CharSet.Unicode,ExactSpelling=true)]
    static extern int GetPackagesByPackageFamily(string family,ref uint count,IntPtr names,ref uint length,IntPtr data);
    [DllImport("kernel32",CharSet=CharSet.Unicode,ExactSpelling=true)]
    static extern int GetPackageFamilyName(IntPtr process,ref uint length,StringBuilder family);
    [DllImport("kernel32")] static extern IntPtr OpenProcess(uint rights,bool inherit,uint pid);
    [DllImport("kernel32")] static extern bool CloseHandle(IntPtr handle);
    [DllImport("kernel32",CharSet=CharSet.Unicode)]
    static extern bool QueryFullProcessImageName(IntPtr process,uint flags,StringBuilder file,ref uint length);
    [ComImport,Guid("45BA127D-10A8-46EA-8AB7-56EA9078943C")] class ActivationManager {}
    [ComImport,Guid("2E941141-7F97-4756-BA1D-9DECDE894A3D"),InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    interface IActivationManager {
        [PreserveSig] int ActivateApplication([MarshalAs(UnmanagedType.LPWStr)]string id,
            [MarshalAs(UnmanagedType.LPWStr)]string args,uint options,out uint pid);
    }
    static bool Installed(string family){
        try{
            uint n=0,length=0;
            return GetPackagesByPackageFamily(family,ref n,IntPtr.Zero,ref length,IntPtr.Zero)==122&&n>0;
        }catch(EntryPointNotFoundException){return false;}
    }
    internal static void Activate(Target app){
        if(!((app.Product=="Xbox"&&app.Launch==XboxId)||(app.Product=="Paint"&&app.Launch==PaintId)))
            throw new InvalidOperationException("Unknown packaged app.");
        ActivateId(app.Launch);
    }
    static uint ActivateId(string id){
        var manager=(IActivationManager)new ActivationManager();
        try{
            uint pid;
            if(manager.ActivateApplication(id,null,0,out pid)<0)
                throw new InvalidOperationException("Windows could not open the installed app. Check its Start menu entry.");
            return pid;
        }finally{Marshal.ReleaseComObject(manager);}
    }
    static bool Equal(string a,string b){return string.Equals(a,b,StringComparison.OrdinalIgnoreCase);}
    internal static List<Target> Launchers(){
        var list=Files.Where(p=>File.Exists(p.Value)).Select(p=>Launcher(p.Key,p.Value)).ToList();
        string edge=EdgePaths.FirstOrDefault(File.Exists);
        if(edge!=null)list.Add(Launcher("Microsoft Edge",edge));
        if(!list.Any(t=>t.App=="Paint")&&Installed(PaintFamily))list.Add(Launcher("Paint",PaintId));
        if(Installed(XboxFamily))list.Add(Launcher("Xbox",XboxId));
        return list;
    }
    static Target Launcher(string name,string path){return new Target{App=name,Title=name,Product=name,Launch=path};}
    internal static bool ValidLauncher(Target t){
        if(t==null||t.Launch==null||t.App!=t.Product)return false;
        if(t.App=="Xbox")return t.Launch==XboxId&&Installed(XboxFamily);
        if(t.App=="Paint"&&t.Launch==PaintId)return Installed(PaintFamily);
        if(t.App=="Microsoft Edge")return EdgePaths.Any(p=>Equal(t.Launch,p));
        string expected;
        return Files.TryGetValue(t.App,out expected)&&Equal(t.Launch,expected);
    }
    internal static string Identify(string app,uint pid){
        if(!Regex.IsMatch(app,@"^(XboxPcApp(?:CE|FT)?|XboxApp|CalculatorApp|Calculator|notepad|mspaint|explorer|msedge)$",RegexOptions.IgnoreCase))return null;
        var handle=OpenProcess(0x1000,false,pid); // Query the selected app's identity only.
        if(handle==IntPtr.Zero)return null;
        try{
            uint size=256;
            var name=new StringBuilder((int)size);
            if(GetPackageFamilyName(handle,ref size,name)==0){
                string family=name.ToString();
                if(Equal(family,XboxFamily))return "Xbox";
                if(Equal(family,"Microsoft.WindowsCalculator_8wekyb3d8bbwe"))return "Calculator";
                if(Equal(family,"Microsoft.WindowsNotepad_8wekyb3d8bbwe"))return "Notepad";
                if(Equal(family,PaintFamily))return "Paint";
            }
            size=1024;name=new StringBuilder((int)size);
            if(!QueryFullProcessImageName(handle,0,name,ref size))return null;
            var path=name.ToString();
            if(EdgePaths.Any(p=>Equal(path,p)))return "Microsoft Edge";
            if(Equal(path,Path.Combine(Windows,"notepad.exe")))return "Notepad";
            return Files.FirstOrDefault(e=>Equal(e.Value,path)).Key;
        }catch(EntryPointNotFoundException){return null;}
        finally{CloseHandle(handle);}
    }
    internal static bool SameWindow(Target a,Target b){
        return a!=null&&b!=null&&a.Handle!=IntPtr.Zero&&a.Handle==b.Handle&&a.Pid==b.Pid&&
            a.ContentHandle==b.ContentHandle&&a.ContentPid==b.ContentPid&&a.App==b.App&&a.Product==b.Product;
    }
    internal static bool Expected(Target requested,Frame seen){
        if(requested==null||seen==null||seen.Window==null||!seen.Active)return false;
        if(requested.Launch==null)return SameWindow(requested,seen.Window)&&requested.Title==seen.Title;
        return requested.Product!=null&&requested.Product==seen.Window.Product&&seen.Window.Launch==null;
    }
}
}
