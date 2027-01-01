using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.Drawing.Imaging;
using System.IO;
using System.Linq;
using System.Runtime.InteropServices;
using System.Text;
using System.Threading;
using System.Threading.Tasks;
using System.Windows.Automation;
using System.Text.RegularExpressions;
using Map=System.Collections.Generic.Dictionary<string,object>;
namespace Skyfall {
sealed class StaleFrameException:InvalidOperationException {
    public StaleFrameException():base("Window changed before input."){}
}
sealed class Target {
    public IntPtr Handle;
    public uint Pid;
    public IntPtr ContentHandle;
    public uint ContentPid;
    public bool IsCalculator;
    public bool Owns(int pid){return pid>0&&(pid==Pid||(ContentHandle!=IntPtr.Zero&&pid==ContentPid));}
    public string App, Title, Launch, Product;
    public override string ToString(){return Launch!=null?"Open "+App:App==Title?App:App+"   ·   "+Title;}
}
sealed class ControlInfo {
    public int Id; public string Name,Role; public Rectangle Box;
    public string Describe(){return Id+" "+Role+" "+Name;}
}
sealed class Frame {
    public Target Window;
    public string Title;
    public Rectangle Bounds;
    public byte[] Picture;
    public int[] Sample;
    public List<ControlInfo> Controls=new List<ControlInfo>();
    public List<string> Disabled=new List<string>();
    // Small, visible static labels only. Field values never enter this list.
    internal readonly List<string> Captions=new List<string>();
    internal bool PartialTree;
    public string Labels(){return string.Join("\n",Controls.Select(c=>c.Describe()));}
    public string Focused;
    public bool Active;
    public bool CanType;
    public string Readout;
    // Local action precondition only. Never serialized to the model or chat.
    internal string EditableValue;
    internal int HotButton;
    public string FocusLabel;
    public bool ChangedAfter(Frame next){
        if(!Same(next)||Labels()!=next.Labels()||Focused!=next.Focused)return true;
        int different=0;
        for(int i=0;i<Sample.Length;i++)if(Sample[i]!=next.Sample[i]&&++different>3)return true;
        return false;
    }
    bool SameLayout(Frame next){
        return next!=null&&Window.Handle==next.Window.Handle&&Window.Pid==next.Window.Pid&&
            Window.ContentHandle==next.Window.ContentHandle&&Window.ContentPid==next.Window.ContentPid&&
            Window.App==next.Window.App&&Bounds==next.Bounds&&Title==next.Title&&
            Sample!=null&&next.Sample!=null&&Sample.Length==next.Sample.Length&&
            Labels()==next.Labels()&&Controls.Select(c=>c.Box).SequenceEqual(next.Controls.Select(c=>c.Box))&&
            Disabled.SequenceEqual(next.Disabled)&&Readout==next.Readout&&PartialTree==next.PartialTree&&Captions.SequenceEqual(next.Captions);
    }
    static bool Different(int a,int b){
        return Math.Abs((a&255)-(b&255))>19||Math.Abs(((a>>8)&255)-((b>>8)&255))>19||Math.Abs(((a>>16)&255)-((b>>16)&255))>19;
    }
    public bool Same(Frame next){
        if(!SameLayout(next))return false;
        int changed=0;
        for(int i=0;i<Sample.Length;i++)if(Different(Sample[i],next.Sample[i])&&++changed>Sample.Length/90)return false;
        return true;
    }
    // A previous click can leave a small native button highlighted. Going to
    // Skyfall to approve removes that tint. Don't ask to approve the same card
    // again for that paint change. This exception never authorizes a raw point.
    internal bool SameForControl(Frame next,Step proposed=null){
        if(Same(next))return true;
        if(!SameLayout(next)||HotButton==0||next.HotButton!=0||Sample.Length!=160*96||
            !ActionPolicy.HasLabels(this)||!ActionPolicy.HasLabels(next)||Focused!=next.Focused||
            FocusLabel!=next.FocusLabel||EditableValue!=next.EditableValue||
            (proposed!=null&&(proposed.Kind!="click"||proposed.Control==null)))return false;
        var hot=Controls.FirstOrDefault(c=>c.Id==HotButton&&c.Role=="Button");
        if(hot==null||hot.Box.Width*hot.Box.Height>Bounds.Width*Bounds.Height/6)return false;
        var colors=new Dictionary<long,int>();int total=0,peak=0;
        for(int i=0;i<Sample.Length;i++){
            int a=Sample[i],b=next.Sample[i];
            if(!Different(a,b))continue;
            if(!hot.Box.Contains(Bounds.X+i%160*Bounds.Width/160,Bounds.Y+i/160*Bounds.Height/96))return false;
            long pair=((long)a<<32)|(uint)b;int count;
            colors.TryGetValue(pair,out count);colors[pair]=count+1;
            total++;peak=Math.Max(peak,count+1);
        }
        return total>0&&peak*10>=total*9;
    }
}
sealed class Step {
    public string Kind,Text,Reason;
    public int Which,X,Y,EndX,EndY;
    public ControlInfo Control;
    public Target Destination;
    public static Step Decode(string raw, Frame f,List<Target> apps){
        var m=Engine.Parse(raw);
        var a=new Step{Kind=Engine.Get(m,"action"),Text=Engine.Get(m,"text"),Reason=Engine.Get(m,"reason")};
        a.Which=Num(m,"id",10000);a.X=Num(m,"x");a.Y=Num(m,"y");a.EndX=Num(m,"toX");a.EndY=Num(m,"toY");
        if(a.Kind=="switch"){
            if(a.Which<1||a.Which>apps.Count)throw new InvalidOperationException("Choose a window and try again.");
            var selected=apps[a.Which-1];
            if(selected.Launch==null&&Computer.RunningCopies(apps,selected.App)>1)
                return new Step{Kind="ask",Reason="Several "+selected.App+" windows are open. Use Choose window or Change window to select the right one, then send your request again."};
            a.Destination=selected;
        } else if(a.Kind!="done"&&a.Kind!="ask"&&a.Kind!="wait"){
            if(f==null)throw new InvalidOperationException("Choose a window for this action.");
            if(a.Kind=="click" || a.Kind=="double" || a.Kind=="right" || a.Kind=="move" || a.Kind=="drag"){
                if(a.Which>0){
                    a.Control=f.Controls.FirstOrDefault(b=>b.Id==a.Which);
                    if(a.Control==null)throw new InvalidOperationException("The requested control isn't available.");
                    var rect=a.Control.Box;
                    a.X=(rect.Left+rect.Width/2-f.Bounds.Left)*1000/f.Bounds.Width;
                    a.Y=(rect.Top+rect.Height/2-f.Bounds.Top)*1000/f.Bounds.Height;
                }
                if(a.X<=0||a.X>=1000||a.Y<=0||a.Y>=1000)throw new InvalidOperationException("No reliable pointer position. Try choosing a clearer view.");
                if(a.Kind=="drag"&&(a.EndX<=0||a.EndX>=1000||a.EndY<=0||a.EndY>=1000))throw new InvalidOperationException("No reliable drag endpoint.");
            }else if(a.Kind=="up"||a.Kind=="down"){
                // Fast plans omit x/y. The detailed planner uses 0,0 for the default pane.
                if(m.ContainsKey("x")!=m.ContainsKey("y"))throw new InvalidOperationException("Both scroll coordinates are required.");
                if(a.X==0&&a.Y==0){a.X=500;a.Y=500;}
                else if(a.X<=0||a.X>=1000||a.Y<=0||a.Y>=1000)
                    throw new InvalidOperationException("The scroll point must be inside the window.");
            }else if(a.Kind=="key"){
                a.Text=a.Text.ToUpperInvariant().Trim().Replace(" ","");
                if(!Computer.Keys.ContainsKey(a.Text))throw new InvalidOperationException("That shortcut is unavailable.");
            }else if(a.Kind=="type"||a.Kind=="replace"){
                if(a.Kind=="replace"&&(f.EditableValue==null||!f.CanType||!f.Active))
                    throw new InvalidOperationException("This field does not support verified replacement.");
                if(a.Text.Length==0||a.Text.Length>1800||a.Text.Any(c=>char.IsControl(c)))throw new InvalidOperationException("Typing is limited to a single visible line up to 1,800 characters.");
            }else throw new InvalidOperationException("Unknown action. Nothing was applied.");
        }
        return a;
    }
    static int Num(Map m,string key,int max=1000){
        if(!m.ContainsKey(key))return 0;
        int v;if(!int.TryParse(Engine.Get(m,key),out v)||v<0||v>max)throw new InvalidOperationException("Invalid point or control number.");return v;
    }
    public string Description(){
        if(Kind=="switch")return Destination.Launch!=null?"Open "+Destination.App:"Switch to "+Destination.App;
        if(Kind=="type")return "Type “"+Text+"”";
        if(Kind=="replace")return "Replace the entire focused field with “"+Text+"”";
        if(Kind=="key")return "Press "+Text;
        if(Kind=="up"||Kind=="down")return "Scroll "+Kind+(X==500&&Y==500?"":" at "+X/10.0+"%, "+Y/10.0+"%");
        if(Kind=="wait")return "Wait for the window";
        return (Kind=="double"?"Double-click":Kind=="right"?"Right-click":char.ToUpper(Kind[0])+Kind.Substring(1))+
            (Control!=null?" “"+Control.Name+"”":" at "+X/10.0+"%, "+Y/10.0+"%")+(Kind=="drag"?" to "+EndX/10.0+"%, "+EndY/10.0+"%":"");
    }
    public bool Routine(Frame f){
        return ActionPolicy.Routine(this,f);
    }
}
static partial class Computer {
    [StructLayout(LayoutKind.Sequential)] struct Rect { public int Left,Top,Right,Bottom; }
    [StructLayout(LayoutKind.Explicit,Size=40)] struct KeyInput {
        [FieldOffset(0)] public int type;
        [FieldOffset(8)] public ushort vk;
        [FieldOffset(10)] public ushort scan;
        [FieldOffset(12)] public uint flags;
    }
    delegate bool EnumProc(IntPtr h,IntPtr arg);
    [DllImport("user32")] static extern bool EnumWindows(EnumProc proc,IntPtr arg);
    [DllImport("user32")] static extern bool IsWindowVisible(IntPtr h);
    [DllImport("user32")] static extern bool IsIconic(IntPtr h);
    [DllImport("user32")] static extern bool IsWindow(IntPtr h);
    [DllImport("user32")] static extern bool IsWindowEnabled(IntPtr h);
    [DllImport("user32",CharSet=CharSet.Unicode)] static extern IntPtr FindWindowEx(IntPtr parent,IntPtr after,string className,string title);
    [DllImport("user32")] static extern uint GetWindowThreadProcessId(IntPtr h,out uint pid);
    [DllImport("user32",CharSet=CharSet.Unicode)] static extern int GetWindowText(IntPtr h,StringBuilder s,int max);
    [DllImport("user32")] static extern bool GetWindowRect(IntPtr h,out Rect r);
    [DllImport("user32")] static extern bool GetClientRect(IntPtr h,out Rect r);
    [DllImport("user32")] static extern bool ClientToScreen(IntPtr h,ref Point p);
    [DllImport("user32")] static extern bool PrintWindow(IntPtr h,IntPtr dc,uint flags);
    [DllImport("user32")] public static extern IntPtr GetForegroundWindow();
    [DllImport("user32")] static extern bool SetForegroundWindow(IntPtr h);
    [DllImport("user32")] static extern bool ShowWindowAsync(IntPtr h,int mode);
    [DllImport("user32")] static extern IntPtr WindowFromPoint(Point pt);
    [DllImport("user32")] static extern IntPtr GetAncestor(IntPtr h,int flag);
    [DllImport("user32")] internal static extern bool SetCursorPos(int x,int y);
    [DllImport("user32")] static extern void mouse_event(uint flags,int x,int y,int delta,UIntPtr extra);
    [DllImport("user32")] static extern uint SendInput(uint n,KeyInput[] input,int sz);
    [DllImport("user32")] static extern short GetAsyncKeyState(int key);
    static readonly int[] ManualInput={1,2,4,5,6,13,16,17,18,32,91,92};
    internal static bool InputHeld(){
        foreach(int key in ManualInput)if(GetAsyncKeyState(key)<0)return true;
        return false;
    }
    [DllImport("user32")] public static extern bool RegisterHotKey(IntPtr h,int id,uint mod,uint key);
    [DllImport("user32")] public static extern bool UnregisterHotKey(IntPtr h,int id);
    [DllImport("dwmapi")] static extern int DwmGetWindowAttribute(IntPtr hwnd,int attribute,out int value,int size);
    static readonly Regex Private=new Regex(@"password|passcode|1password|bitwarden|keepass|lastpass|credential|authenticator|sign[- ]?in|log[- ]?in|private key|wallet|banking|checkout|payment|windows security|user account control",RegexOptions.IgnoreCase);
    static readonly Regex Denied=new Regex(@"^(cmd|powershell|pwsh|windowsterminal|conhost|wsl|bash|regedit|taskmgr|mmc|mstsc|credentialuibroker|systemsettings|consent|securityhealthsystray|devenv|code|vscodium|rundll32|msiexec|logonui)$",RegexOptions.IgnoreCase);
    static string Title(IntPtr h){var buf=new StringBuilder(512);GetWindowText(h,buf,buf.Capacity);return buf.ToString();}
    static bool PrivateTitle(string title){return Private.IsMatch(title)||Regex.IsMatch(title,@"^(Run|Program Manager|Task Switching|Windows Input Experience|Settings|Windows PowerShell|Command Prompt)$",RegexOptions.IgnoreCase);}
    public static List<Target> Windows(){
        var list=new List<Target>();int self=Process.GetCurrentProcess().Id;
        EnumWindows((h,arg)=>{
            try{
                if(!IsWindowVisible(h)||!IsWindowEnabled(h))return true;
                uint id;GetWindowThreadProcessId(h,out id);if(id==self||id<5)return true;
                string title=Title(h);if(string.IsNullOrWhiteSpace(title)||PrivateTitle(title))return true;
                int hidden;if(DwmGetWindowAttribute(h,14,out hidden,4)==0 && hidden!=0)return true;
                string app;using(var p=Process.GetProcessById((int)id))app=p.ProcessName;
                if(Denied.IsMatch(app))return true;
                var target=new Target{Handle=h,Title=title,Pid=id,App=app};
                if(string.Equals(app,"ApplicationFrameHost",StringComparison.OrdinalIgnoreCase)){
                    var child=FindWindowEx(h,IntPtr.Zero,"Windows.UI.Core.CoreWindow",null);uint childId;
                    if(child==IntPtr.Zero||GetAncestor(child,2)!=h||GetWindowThreadProcessId(child,out childId)==0||!IsWindowVisible(child))return true;
                    using(var hosted=Process.GetProcessById((int)childId))target.App=hosted.ProcessName;
                    if(Denied.IsMatch(target.App))return true;
                    target.ContentHandle=child;target.ContentPid=childId;
                    target.IsCalculator=target.App.Equals("CalculatorApp",StringComparison.OrdinalIgnoreCase)&&title=="Calculator";
                }
                target.Product=WindowsApps.Identify(target.App,target.ContentPid==0?id:target.ContentPid);
                if(target.Product=="Xbox")target.App="Xbox";
                if(target.Product=="Calculator"&&title=="Calculator")target.IsCalculator=true;
                list.Add(target);
            }catch{}
            return true;
        },IntPtr.Zero);
        return list;
    }
    public static List<Target> Catalog(Target current){
#if TEST
        if(LiveChecks.Restricted)return LiveChecks.Targets(current);
#endif
        var list=Windows().Where(t=>current==null||t.Handle!=current.Handle).Take(28).ToList();
        list.AddRange(Launchers());
        return list;
    }
    internal static int RunningCopies(List<Target> apps,string app){
        return apps.Count(t=>t.Launch==null&&string.Equals(t.App,app,StringComparison.OrdinalIgnoreCase));
    }
    internal static string DescribeCatalog(List<Target> apps){
        // Window titles stay in the local picker until the user has selected the window.
        var lines=new List<string>();
        var seen=new Dictionary<string,int>(StringComparer.OrdinalIgnoreCase);
        for(int i=0;i<apps.Count;i++){
            var t=apps[i];
            string label=(i+1)+" "+(t.Launch==null?"running ":"launch ")+t.App;
            int count=t.Launch==null?RunningCopies(apps,t.App):0;
            if(count>1){
                int previous;seen.TryGetValue(t.App,out previous);
                seen[t.App]=previous+1;
                label+=" (window "+(previous+1)+" of "+count+")";
            }
            lines.Add(label);
        }
        if(seen.Count>0)lines.Add("For an app with multiple numbered windows, use ask to have the user choose its window in Skyfall. Never guess by number.");
        return string.Join("\n",lines);
    }
    public static List<Target> Launchers(){
        return WindowsApps.Launchers();
    }
    static void Check(Target w){
        uint pid;GetWindowThreadProcessId(w.Handle,out pid);
        if(pid!=w.Pid||!IsWindow(w.Handle)||!IsWindowVisible(w.Handle)||!IsWindowEnabled(w.Handle)||IsIconic(w.Handle))
            throw new InvalidOperationException("The window closed, was minimized, or opened a dialog. Choose it again.");
        if(PrivateTitle(Title(w.Handle)))throw new InvalidOperationException("Paused at a sensitive window. Take over manually.");
        if(w.ContentHandle!=IntPtr.Zero){
            uint childId;
            if(!IsWindowVisible(w.ContentHandle)||GetAncestor(w.ContentHandle,2)!=w.Handle||
                GetWindowThreadProcessId(w.ContentHandle,out childId)==0||childId!=w.ContentPid)
                throw new InvalidOperationException("The hosted app changed. Select the window again.");
        }
    }
    static AutomationElement FocusGuard(Target w){
        Check(w);
        if(GetForegroundWindow()!=w.Handle)throw new InvalidOperationException("Windows kept another app in front. Bring the selected window forward, then retry. No input sent.");
        var focus=AutomationElement.FocusedElement;
        if(focus==null||focus.Current.IsPassword||!w.Owns(focus.Current.ProcessId))
            throw new InvalidOperationException("Cannot verify the focused control. No input sent.");
        return focus;
    }
    static Rectangle Bounds(Target w){
        Rect r;if(!GetWindowRect(w.Handle,out r))throw new InvalidOperationException("Window unavailable.");
        var bounds=Rectangle.FromLTRB(r.Left,r.Top,r.Right,r.Bottom);
        if(bounds.Width<80||bounds.Height<60||bounds.Width>8000||bounds.Height>6000)throw new InvalidOperationException("Resize the window and try again.");
        return bounds;
    }
    // Geometry checks for passive guide ink never focus, click or move the mouse.
    internal static bool StillVisible(Frame f,Rectangle box){
        try{
            Check(f.Window);
            var center=new Point(box.Left+box.Width/2,box.Top+box.Height/2);
            return f.Bounds.Contains(box)&&Bounds(f.Window)==f.Bounds&&Title(f.Window.Handle)==f.Title&&
                GetAncestor(WindowFromPoint(center),2)==f.Window.Handle;
        }catch{return false;}
    }
    internal static bool TitleMatches(Frame f){
        try{Check(f.Window);return Title(f.Window.Handle)==f.Title;}catch{return false;}
    }
    static void CheckSource(IntPtr foreground,Target source){
        uint pid;GetWindowThreadProcessId(foreground,out pid);
        if(pid==System.Diagnostics.Process.GetCurrentProcess().Id)return;
        if(source==null||foreground!=source.Handle)
            throw new InvalidOperationException("Another app took focus. Return to Skyfall and try again.");
        Check(source);
    }
    public static Target Switch(Target target,CancellationToken ct,Target source=null){
        ct.ThrowIfCancellationRequested();
        if(target.Launch==null){Focus(target,ct,source);return target;}
        if(!WindowsApps.ValidLauncher(target))throw new InvalidOperationException("That app is not available. Select its running window.");
        CheckSource(GetForegroundWindow(),source);ct.ThrowIfCancellationRequested();
        if(target.Launch==WindowsApps.XboxId||target.Launch==WindowsApps.PaintId)WindowsApps.Activate(target);
        else using(var p=Process.Start(new ProcessStartInfo(target.Launch){UseShellExecute=false})){}
        for(int i=0;i<(target.Product=="Xbox"?80:35);i++){
            ct.ThrowIfCancellationRequested();Thread.Sleep(180);
            var w=Windows().FirstOrDefault(x=>x.Handle==GetForegroundWindow()&&x.Product==target.Product);
            if(w!=null)return w;
        }
        throw new InvalidOperationException("I couldn’t verify "+target.App+" in front. Select its window to continue.");
    }
    public static void Focus(Target w,CancellationToken ct,Target source=null){
        BringForward(w,ct,source);
        FocusGuard(w);
    }
    // Foreground ownership alone is enough to inspect the selected window.
    // It never grants permission to type into its currently focused control.
    static void BringForward(Target w,CancellationToken ct,Target source=null){
        ct.ThrowIfCancellationRequested();
        var foreground=GetForegroundWindow();
        if(foreground!=w.Handle)CheckSource(foreground,source);
        if(IsIconic(w.Handle)){ShowWindowAsync(w.Handle,9);Thread.Sleep(350);}
        Check(w);
        if(GetForegroundWindow()==w.Handle)return;
        ct.ThrowIfCancellationRequested();
        if(GetForegroundWindow()!=w.Handle){
            if(GetForegroundWindow()!=foreground)throw new InvalidOperationException("The active window changed. Skyfall stopped.");
            SetForegroundWindow(w.Handle);
        }
        for(int i=0;i<10&&GetForegroundWindow()!=w.Handle;i++){ct.ThrowIfCancellationRequested();Thread.Sleep(75);}
        Thread.Sleep(120);ct.ThrowIfCancellationRequested();
        Check(w);
        if(GetForegroundWindow()!=w.Handle)throw new InvalidOperationException("Windows kept another app in front. No input sent.");
    }
    public static byte[] Picture(Image src){
        double scale=Math.Min(1,1344.0/Math.Max(src.Width,src.Height));
        using(var small=new Bitmap(src,Math.Max(1,(int)(src.Width*scale)),Math.Max(1,(int)(src.Height*scale))))
        using(var stream=new MemoryStream()){small.Save(stream,ImageFormat.Jpeg);return stream.ToArray();}
    }
    public static Frame Capture(Target w,bool controls,bool makePreview=true){
        Check(w);var f=new Frame{Window=w,Title=Title(w.Handle),Bounds=Bounds(w)};
        if(GetForegroundWindow()==w.Handle){
            f.Active=true;
            var ae=FocusGuard(w);
            if(ae!=null){
                f.Focused=string.Join(".",ae.GetRuntimeId());
                var kind=ae.Current.ControlType;
                f.CanType=kind==ControlType.Edit||kind==ControlType.Document||kind==ControlType.ComboBox;
                if(kind==ControlType.Edit&&ae.Current.IsEnabled&&!ae.Current.IsOffscreen){
                    object pattern;
                    if(ae.TryGetCurrentPattern(ValuePattern.Pattern,out pattern)){
                        var value=((ValuePattern)pattern).Current;
                        if(!value.IsReadOnly){
                            var text=value.Value;
                            if(text!=null&&text.Length<=1800&&!text.Any(char.IsControl))f.EditableValue=text;
                        }
                    }
                }
            }
        }
        var root=AutomationElement.FromHandle(w.Handle);
        if(root==null||root.Current.IsPassword)throw new InvalidOperationException("This window cannot be inspected.");
        var passwords=root.FindAll(TreeScope.Descendants,new PropertyCondition(AutomationElement.IsPasswordProperty,true));
        foreach(AutomationElement password in passwords)
            if(!password.Current.IsOffscreen)throw new InvalidOperationException("Password field visible. No screenshot taken.");
        if(w.IsCalculator){
            var result=root.FindFirst(TreeScope.Descendants,new PropertyCondition(AutomationElement.AutomationIdProperty,"CalculatorResults"));
            if(result!=null&&!result.Current.IsOffscreen&&!result.Current.IsPassword&&w.Owns(result.Current.ProcessId))
                f.Readout=result.Current.Name;
        }
        if(controls){
            var types=new List<ControlType>{ControlType.Button,ControlType.CheckBox,ControlType.RadioButton,ControlType.Edit,ControlType.MenuItem,ControlType.ComboBox,ControlType.TabItem,ControlType.ListItem,ControlType.Hyperlink,ControlType.TreeItem};
            bool labels=!w.IsCalculator&&ActionPolicy.LocalPanel(w,f.Title);
            if(labels)types.AddRange(new[]{ControlType.Text,ControlType.Document,ControlType.Image,ControlType.DataGrid});
            var query=new OrCondition(types.Select(t=>(Condition)new PropertyCondition(AutomationElement.ControlTypeProperty,t)).ToArray());
            // Fetch a consistent property snapshot in one UI Automation call rather
            // than making a cross-process call for every property of every key.
            var cache=new CacheRequest{AutomationElementMode=AutomationElementMode.None,TreeScope=TreeScope.Element};
            foreach(var property in new[]{AutomationElement.IsOffscreenProperty,AutomationElement.IsPasswordProperty,
                AutomationElement.ProcessIdProperty,AutomationElement.BoundingRectangleProperty,AutomationElement.NameProperty,
                AutomationElement.ControlTypeProperty,AutomationElement.IsEnabledProperty,AutomationElement.HasKeyboardFocusProperty})cache.Add(property);
            AutomationElementCollection elems;
            using(cache.Activate())elems=root.FindAll(TreeScope.Descendants,new AndCondition(query,
                new PropertyCondition(AutomationElement.IsOffscreenProperty,false),
                new PropertyCondition(AutomationElement.IsPasswordProperty,false)));
            foreach(AutomationElement e in elems){
                if(f.Controls.Count>=90){f.PartialTree=true;break;}
                try{
                    var c=e.Cached;if(c.IsOffscreen||c.IsPassword||!w.Owns(c.ProcessId)){f.PartialTree=true;continue;}
                    if(c.ControlType==ControlType.Document||c.ControlType==ControlType.Image||c.ControlType==ControlType.DataGrid){f.PartialTree=true;continue;}
                    var b=c.BoundingRectangle;
                    if(b.IsEmpty||b.Width<5||b.Height<5)continue;
                    var box=new Rectangle((int)b.Left,(int)b.Top,(int)b.Width,(int)b.Height);
                    if(!f.Bounds.Contains(box))continue;
                    if(c.ControlType==ControlType.Text){
                        var caption=(c.Name??"").Trim();
                        if(caption.Length==0)continue;
                        if(caption.Length>120||f.Captions.Count>=8||caption.Any(char.IsControl)||Private.IsMatch(caption))f.PartialTree=true;
                        else f.Captions.Add(caption);
                        continue;
                    }
                    var label=(c.Name??"").Trim().Replace('\n',' ');
                    if(string.IsNullOrEmpty(label)){f.PartialTree=true;continue;}
                    if(label.Length>80)f.PartialTree=true;
                    var entry=new ControlInfo{Id=f.Controls.Count+1,Role=c.ControlType.ProgrammaticName.Substring(12),Name=label.Substring(0,Math.Min(80,label.Length)),Box=box};
                    if(!c.IsEnabled){if(f.Disabled.Count<25)f.Disabled.Add(entry.Role+" "+entry.Name);continue;}
                    f.Controls.Add(entry);
                    if(c.HasKeyboardFocus)f.FocusLabel=entry.Describe();
                }catch(ElementNotAvailableException){f.PartialTree=true;}
            }
        }
        if(f.Active&&ActionPolicy.HasLabels(f)){
            var pt=System.Windows.Forms.Cursor.Position;
            var hot=f.Controls.Where(c=>c.Box.Contains(pt)).ToList();
            if(hot.Count==1&&hot[0].Role=="Button"&&GetAncestor(WindowFromPoint(pt),2)==w.Handle)f.HotButton=hot[0].Id;
        }
        using(var b=new Bitmap(f.Bounds.Width,f.Bounds.Height,PixelFormat.Format24bppRgb)){
            using(var g=Graphics.FromImage(b)){var dc=g.GetHdc();try{
                if(!PrintWindow(w.Handle,dc,2))throw new InvalidOperationException("This app doesn't provide a window image.");
            }finally{g.ReleaseHdc(dc);}}
            f.Sample=new int[160*96];int high=0;
            var client=f.Bounds;Rect area;var origin=new Point(0,0);
            if(GetClientRect(w.Handle,out area)&&ClientToScreen(w.Handle,ref origin)&&area.Right>0&&area.Bottom>0)
                client=new Rectangle(origin.X,origin.Y,area.Right,area.Bottom);
            for(int i=0;i<f.Sample.Length;i++){
                int x=i%160*b.Width/160,y=i/160*b.Height/96;
                if(!client.Contains(x+f.Bounds.Left,y+f.Bounds.Top))continue;
                var p=b.GetPixel(x,y);f.Sample[i]=p.ToArgb();if(p.R+p.G+p.B>40)high++;
            }
            if(high<65)throw new InvalidOperationException("The window returned a blank preview. Restore it or try another app.");
            if(makePreview)f.Picture=Picture(b);
        }
        Check(w);
        if(Bounds(w)!=f.Bounds||Title(w.Handle)!=f.Title)throw new InvalidOperationException("The window changed during capture. Try again.");
        return f;
    }
    public static readonly Dictionary<string,int[]> Keys=new Dictionary<string,int[]>{
        {"ENTER",new[]{13}},{"ESC",new[]{27}},{"TAB",new[]{9}},{"SHIFT+TAB",new[]{16,9}},
        {"UP",new[]{38}},{"DOWN",new[]{40}},{"LEFT",new[]{37}},{"RIGHT",new[]{39}},
        {"HOME",new[]{36}},{"END",new[]{35}},{"BACKSPACE",new[]{8}},{"SPACE",new[]{32}},
        {"PAGEUP",new[]{33}},{"PAGEDOWN",new[]{34}},{"CTRL+A",new[]{17,65}},{"CTRL+F",new[]{17,70}},
        {"CTRL+Z",new[]{17,90}},{"CTRL+S",new[]{17,83}},{"CTRL+L",new[]{17,76}},{"CTRL+N",new[]{17,78}},
        {"CTRL+T",new[]{17,84}},{"CTRL+O",new[]{17,79}},{"CTRL+HOME",new[]{17,36}},{"CTRL+END",new[]{17,35}}
    };
    static void Keyboard(Step s){
        var seq=new List<KeyInput>();
        if(s.Kind=="type"){
            foreach(char c in s.Text){
                seq.Add(new KeyInput{type=1,scan=c,flags=4});seq.Add(new KeyInput{type=1,scan=c,flags=6});
            }
        }else{
            foreach(int k in Keys[s.Text])seq.Add(new KeyInput{type=1,vk=(ushort)k});
            foreach(int k in Keys[s.Text].Reverse())seq.Add(new KeyInput{type=1,vk=(ushort)k,flags=2});
        }
        if(SendInput((uint)seq.Count,seq.ToArray(),40)!=seq.Count)throw new InvalidOperationException("Windows declined some or all keyboard input. Check the result.");
    }
    static Point At(Rectangle r,int x,int y){return new Point(r.X+(r.Width-1)*x/1000,r.Y+(r.Height-1)*y/1000);}
    static void PointGuard(Frame f,Point p){
        if(!f.Bounds.Contains(p)||GetAncestor(WindowFromPoint(p),2)!=f.Window.Handle)throw new InvalidOperationException("The point is covered or outside the window.");
        var e=AutomationElement.FromPoint(new System.Windows.Point(p.X,p.Y));
        if(e==null||!e.Current.IsEnabled||e.Current.IsPassword||!f.Window.Owns(e.Current.ProcessId))throw new InvalidOperationException("That control is private or unavailable.");
    }
    public static void Perform(Frame plan,Step s,CancellationToken ct,bool automatic=false,PointerLease pointer=null){
        if(pointer==null){pointer=new PointerLease();pointer.Arm();}
        pointer.Check(ct);
        Target w=plan.Window;
        if(automatic&&plan.Active&&GetForegroundWindow()!=w.Handle)
            throw new InvalidOperationException("Focus changed while planning. I paused before sending input.");
        Focus(w,ct);
        var now=Capture(w,true,false);ct.ThrowIfCancellationRequested();
        if(!plan.SameForControl(now,s))throw new StaleFrameException();
        if(s.Control!=null&&!now.Controls.Any(b=>b.Name==s.Control.Name&&b.Role==s.Control.Role&&b.Box==s.Control.Box))
            throw new InvalidOperationException("The proposed control changed. Stopped.");
        FocusGuard(w);
        if(InputHeld())throw new InvalidOperationException("Manual input detected. Stopped.");
        if(s.Kind=="replace"){
            var field=AutomationElement.FocusedElement;object raw;
            if(field==null||field.Current.IsPassword||!w.Owns(field.Current.ProcessId)||
                field.Current.ControlType!=ControlType.Edit||!field.Current.HasKeyboardFocus||
                plan.Focused==null||plan.Focused!=now.Focused||plan.Focused!=string.Join(".",field.GetRuntimeId())||
                plan.EditableValue==null||now.EditableValue!=plan.EditableValue||
                !field.TryGetCurrentPattern(ValuePattern.Pattern,out raw))throw new StaleFrameException();
            var value=(ValuePattern)raw;
            if(value.Current.IsReadOnly||value.Current.Value!=plan.EditableValue)throw new StaleFrameException();
            FocusGuard(w);pointer.Check(ct);
            value.SetValue(s.Text);
            for(int i=0;i<8;i++){
                ct.ThrowIfCancellationRequested();
                if(value.Current.Value==s.Text)return;
                Thread.Sleep(60);
            }
            throw new InvalidOperationException("The field did not retain the reviewed value. Check it manually before retrying.");
        }
        if(s.Kind=="key"||s.Kind=="type"){
            if(plan.Focused!=null&&now.Focused!=plan.Focused)throw new InvalidOperationException("The focused control changed. Please review this window again.");
            if(automatic&&s.Kind=="type"&&(now.EditableValue!=""||now.FocusLabel!=plan.FocusLabel||plan.Focused==null))throw new StaleFrameException();
            if(s.Kind=="type"){
                var edit=AutomationElement.FocusedElement;
                if(edit==null||edit.Current.IsPassword||!w.Owns(edit.Current.ProcessId)||
                    (edit.Current.ControlType!=ControlType.Edit&&edit.Current.ControlType!=ControlType.Document&&edit.Current.ControlType!=ControlType.ComboBox))
                    throw new InvalidOperationException("Choose an editable field before typing.");
            }
            FocusGuard(w);pointer.Check(ct);Keyboard(s);return;
        }
        var p=At(now.Bounds,s.X,s.Y);
        PointGuard(now,p);
        pointer.Move(p,ct);
        Thread.Sleep(automatic&&s.Control!=null?45:95);ct.ThrowIfCancellationRequested();
        if(s.Kind=="move")return;
        FocusGuard(w);PointGuard(now,p);
        var actual=System.Windows.Forms.Cursor.Position;
        if(actual!=p)throw new InvalidOperationException("The pointer moved. Stopped.");
        pointer.Check(ct);
        if(s.Kind=="up"||s.Kind=="down"){mouse_event(2048,0,0,s.Kind=="up"?360:-360,UIntPtr.Zero);return;}
        for(int i=0;i<(s.Kind=="double"?2:1);i++){
            ct.ThrowIfCancellationRequested();
            if(i>0){Thread.Sleep(55);ct.ThrowIfCancellationRequested();if(GetForegroundWindow()!=w.Handle||System.Windows.Forms.Cursor.Position!=p||WindowFromPoint(p)==IntPtr.Zero||GetAncestor(WindowFromPoint(p),2)!=w.Handle)return;}
            bool right=s.Kind=="right";
            pointer.Check(ct);
            mouse_event(right?8u:2u,0,0,0,UIntPtr.Zero);
            try {
                if(s.Kind=="drag"){
                    var end=At(now.Bounds,s.EndX,s.EndY);
                    for(int j=1;j<=20;j++){
                        ct.ThrowIfCancellationRequested();var q=new Point(p.X+(end.X-p.X)*j/20,p.Y+(end.Y-p.Y)*j/20);
                        if(GetForegroundWindow()!=w.Handle||GetAncestor(WindowFromPoint(q),2)!=w.Handle)throw new InvalidOperationException("Drag stopped at a window boundary.");
                        pointer.Move(q,ct);Thread.Sleep(14);
                    }
                }
            }finally{mouse_event(right?16u:4u,0,0,0,UIntPtr.Zero);}
        }
    }
}
}
