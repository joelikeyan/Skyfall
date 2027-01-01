using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading.Tasks;
using System.Runtime.InteropServices;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Input;
using System.Windows.Interop;
using System.Windows.Markup;
using System.Windows.Media;
using System.Windows.Threading;
using System.Windows.Automation;
using Screen=System.Windows.Forms.Screen;
namespace Skyfall {
partial class App {
    // Both views share the original window, composer, cancellation token and approval flow.
    // A second automation host would be able to race the first host for input.
    Border bar;
    bool barActive,small,pinned=true,light,showBarKey,sizing,startInBar=true,rememberShape;
    bool Desktop {get{return mode=="Screen"||mode=="Guide";}}
    string pane="",settingsTab="General",latest="",lastState="";
    Rect workspaceRect=Rect.Empty;
    Point? barOrigin;
    bool maximized;
    readonly Dictionary<string,Brush> night=new Dictionary<string,Brush>();
    [DllImport("gdi32")] static extern IntPtr CreateRoundRectRgn(int l,int t,int r,int b,int w,int h);
    [DllImport("gdi32")] static extern bool DeleteObject(IntPtr obj);
    [DllImport("user32")] static extern int SetWindowRgn(IntPtr h,IntPtr region,bool repaint);
    T Bar<T>(string name) where T:class{return (T)bar.FindName(name);}
    Button Btn(string name){return Bar<Button>(name);}
    TextBox Goal{get{return Bar<TextBox>("Goal");}}
    void Visible(string name,bool value){Bar<UIElement>(name).Visibility=value?Visibility.Visible:Visibility.Collapsed;}
    void On(string name,Action act){Btn(name).Click+=(o,e)=>act();}
    static void StyleButton(Button b,bool selected,bool positive=false){
        b.SetResourceReference(Control.BackgroundProperty,selected?(positive?"Ready":"Selected"):"Canvas");
        if(!selected)b.Background=Brushes.Transparent;
        b.SetResourceReference(Control.ForegroundProperty,selected?(positive?"Mint":"Ink"):"Soft");
    }
    void ApplyTheme(){
        string[] keys={"Ink","Soft","Faint","Canvas","Field","Selected","Inset","Rim","Line","Accent","Mint","Ready","Gold","Danger","OnAccent"};
        string[] day={"#101D3C","#344973","#46608D","#FAFBFF","#E9EFFF","#D8E3FF","#EFF3FC","#A4B7DE","#D2DDF6","#3659AB","#006750","#D4F4E8","#8E5900","#A3312B","#FFFFFF"};
        for(int i=0;i<keys.Length;i++){
            if(!night.ContainsKey(keys[i]))night[keys[i]]=(Brush)bar.Resources[keys[i]];
            bar.Resources[keys[i]]=light?ColorOf(day[i]):night[keys[i]];
        }
        if(barActive)win.Background=(Brush)bar.Resources["Canvas"];
        if(barActive)RefreshBar();
    }
    void InitBar(){
        using(var stream=Resource("Bar.xaml"))bar=(Border)XamlReader.Load(stream);
        UI<ContentControl>("BarHost").Content=bar;
        UI<Grid>("Root").Children.Remove(UI<ContentControl>("BarHost"));
        Bar<Image>("Badge").Source=Bar<Image>("MiniBadge").Source=win.Icon;
        Btn("Studio").Content=Icon("\uE8A7","Workspace");
        Btn("Context").Content=Icon("\uE8BD","Context");
        Btn("Planner").Content=Icon("\uE9D9","Planner");
        Btn("Settings").Content=Icon("\uE713","Settings");
        foreach(var name in new[]{"Context","Planner","Settings","Log"}){
            var tab=name;On(tab,()=>OpenPane(pane==tab?"":tab));
        }
        foreach(var b in new[]{"Minimize","Hide"})On(b,()=>{EndFollow();win.WindowState=WindowState.Minimized;});
        foreach(var b in new[]{"Exit","Quit"})On(b,()=>win.Close());
        foreach(var b in new[]{"Top","MiniBadge"})Bar<FrameworkElement>(b).MouseLeftButtonDown+=(s,e)=>{
            if(e.Handled||e.LeftButton!=MouseButtonState.Pressed)return;
            if(e.ClickCount==2)Compact(!small);
            else {try{win.DragMove();}catch(InvalidOperationException){}}
            e.Handled=true;
        };
        On("Model",ChooseModel);
        On("Pin",()=>{pinned=!pinned;SavePrefs();RefreshBar();});
        On("Studio",()=>SwitchView(false));
        On("Fold",()=>Compact(true));On("Unfold",()=>Compact(false));
        On("Mode",Modes);
        On("Pick",()=>{if(Desktop)PickWindow();else if(mode=="Code")SwitchView(false);else Attach();});
        On("Follow",ToggleFollow);On("InkToggle",()=>{showInk=!showInk;if(!showInk)ClearInk();SavePrefs();RefreshBar();});
        On("Erase",ClearInk);
        On("Watch",()=>WatchMode(!watchRequested));
        On("Access",()=>{if(mode=="Screen")ToggleAuto();else if(mode=="Guide")Modes();else if(mode=="Code")OpenSource();else New("Talk");});
        On("Wake",ToggleWake);
        On("LiveChat",ToggleLiveChat);
        On("Read",()=>{spoken=!spoken;if(!spoken)Quiet();Speaker();SavePrefs();RefreshBar();});
        On("Dismiss",DismissResult);
        On("Record",()=>{if(small)Compact(false);TalkNow();});
        On("Submit",async()=>{if(StopButton)Stop();else if(hearing)Listen();else await SubmitBar();});
        Bar<Image>("Thumb").MouseLeftButtonUp+=(o,e)=>{
            if(shot==null||Busy||hearing)return;SwitchView(false);
            UI<Image>("Zoomed").Source=UI<Image>("Snapshot").Source;Show("Zoom",true);
        };
        Box("Prompt").TextChanged+=(o,e)=>{
            if(Goal.Text!=Box("Prompt").Text){Goal.Text=Box("Prompt").Text;Goal.CaretIndex=Goal.Text.Length;}
        };
        Goal.TextChanged+=(o,e)=>{
            Visible("Placeholder",Goal.Text.Length==0);
            if(Box("Prompt").Text!=Goal.Text){Box("Prompt").Text=Goal.Text;Box("Prompt").CaretIndex=Goal.Text.Length;}
        };
        Goal.PreviewKeyDown+=async(o,e)=>{
            if(e.Key==Key.Enter&&Keyboard.Modifiers==ModifierKeys.None){
                e.Handled=true;if(!e.IsRepeat&&!Busy&&!hearing)await SubmitBar();
            }
        };
        win.SizeChanged+=(o,e)=>{if(barActive&&!sizing)ClipAndPlace();};
        win.StateChanged+=(o,e)=>{
            if(win.WindowState!=WindowState.Minimized)return;
            EndFollow();ClearInk();
            if(watchRequested&&Busy)Stop();
            else if(hearing||voiceOn){Quiet();SetStatus("Conversation paused when you minimized Skyfall.");}
        };
        B("ToBar").Content=Icon("\uE8A7","Floating bar");
        B("ToBar").Click+=(o,e)=>SwitchView(true);
        ApplyTheme();
        foreach(string k in new[]{"Pin","Fold","Minimize","Exit","Unfold","Hide","Quit","Dismiss","Record","Submit","Model"})
            AutomationProperties.SetName(Btn(k),Btn(k).ToolTip.ToString());
    }
    async Task SubmitBar(){
        if(string.IsNullOrWhiteSpace(Goal.Text)){
            if(small)Compact(false);
            if(!online)await Connect();else FocusComposer();
            return;
        }
        if(small)Compact(false);
        if(mode=="Guide"&&target==null){SetStatus("Choose the window to explain. Guide only looks at what you select.");PickWindow();return;}
        await Send();
    }
    void FocusComposer(){
        if(closing)return;
        var box=barActive?Goal:Box("Prompt");box.Focus();Keyboard.Focus(box);
    }
    void Compact(bool collapse){
        if(!barActive||small==collapse)return;
        if(collapse&&(Busy||hearing))return;
        if(collapse){EndFollow();OpenPane("");}
        small=collapse;rememberShape=collapse;
        Shape();RefreshBar();if(win.IsLoaded){ClipAndPlace();FocusComposer();SavePrefs();}
    }
    void Shape(){
        Visible("MiniBadge",small);Visible("MiniButtons",small);Visible("Top",!small);
        Visible("Controls",!small);Visible("Mode",!small);
        bar.Padding=small?new Thickness(5):new Thickness(15,11,15,11);
        bar.CornerRadius=new CornerRadius(small?31:21);
        Bar<Border>("Compose").Background=small?Brushes.Transparent:(Brush)bar.Resources["Field"];
        Bar<Border>("Compose").BorderBrush=small?Brushes.Transparent:(Brush)bar.Resources["Line"];
        Goal.MaxHeight=small?30:93;
        Goal.VerticalScrollBarVisibility=small?ScrollBarVisibility.Hidden:ScrollBarVisibility.Auto;
        win.Width=small?536:742;
    }
    void SwitchView(bool floating,bool allowBusy=false){
        if(barActive==floating||closing||(!allowBusy&&(Busy||hearing)))return;
        sizing=true;
        try{
            EndFollow();
            if(floating){
                maximized=win.WindowState==WindowState.Maximized;
                if(maximized)win.WindowState=WindowState.Normal;
                if(win.IsLoaded&&win.ActualWidth>0)workspaceRect=new Rect(win.Left,win.Top,win.ActualWidth,win.ActualHeight);
                barActive=true;small=rememberShape&&!Busy&&!hearing;
                win.MinWidth=0;win.MinHeight=0;win.WindowStyle=WindowStyle.None;
                win.ResizeMode=ResizeMode.NoResize;
                win.SizeToContent=SizeToContent.Height;
                win.WindowStartupLocation=WindowStartupLocation.Manual;
                win.Background=(Brush)bar.Resources["Canvas"];
                if(barOrigin.HasValue){win.Left=barOrigin.Value.X;win.Top=barOrigin.Value.Y;}
                // Keep hidden editors out of the active accessibility tree and keyboard traversal.
                UI<Grid>("Root").Children.Remove(UI<Grid>("Workspace"));
                UI<Grid>("Root").Children.Add(UI<ContentControl>("BarHost"));
                Show("Workspace",false);Show("BarHost",true);Shape();RefreshBar();
                if(!barOrigin.HasValue){
                    var area=WorkArea();win.Left=area.X+Math.Max(0,(area.Width-win.Width)/2);win.Top=area.Top+28;
                }
                if(pane!="")OpenPane(pane);
            }else{
                if(!double.IsNaN(win.Left)&&!double.IsNaN(win.Top))barOrigin=new Point(win.Left,win.Top);
                barActive=false;win.Topmost=false;
                if(hwnd!=IntPtr.Zero)SetWindowRgn(hwnd,IntPtr.Zero,true);
                win.SizeToContent=SizeToContent.Manual;win.WindowStyle=WindowStyle.SingleBorderWindow;
                win.ResizeMode=ResizeMode.CanResize;win.MinWidth=840;win.MinHeight=590;win.Background=ColorOf("#090E20");
                win.Width=workspaceRect.IsEmpty?Math.Max(840,Math.Min(1160,SystemParameters.WorkArea.Width-24)):workspaceRect.Width;
                win.Height=workspaceRect.IsEmpty?Math.Max(590,Math.Min(792,SystemParameters.WorkArea.Height-24)):workspaceRect.Height;
                if(!workspaceRect.IsEmpty){win.Left=workspaceRect.Left;win.Top=workspaceRect.Top;}
                else{var r=WorkArea();win.Left=r.X+(r.Width-win.Width)/2;win.Top=r.Y+Math.Max(0,(r.Height-win.Height)/2);}
                UI<Grid>("Root").Children.Remove(UI<ContentControl>("BarHost"));
                UI<Grid>("Root").Children.Add(UI<Grid>("Workspace"));
                Show("Workspace",true);Show("BarHost",false);
                if(maximized)win.WindowState=WindowState.Maximized;
            }
            if(!allowBusy&&win.IsLoaded){startInBar=floating;SavePrefs();}
        }finally{sizing=false;}
        if(win.IsLoaded){
            win.UpdateLayout();if(floating)ClipAndPlace();
            if(!Busy)FocusComposer();
        }
    }
    Rect WorkArea(){
        if(hwnd==IntPtr.Zero||PresentationSource.FromVisual(win)==null)return SystemParameters.WorkArea;
        var area=Screen.FromHandle(hwnd).WorkingArea;
        var m=PresentationSource.FromVisual(win).CompositionTarget.TransformFromDevice;
        return new Rect(m.Transform(new Point(area.Left,area.Top)),m.Transform(new Point(area.Right,area.Bottom)));
    }
    void ClipAndPlace(){
        if(sizing||win.WindowState!=WindowState.Normal||!barActive||hwnd==IntPtr.Zero||!win.IsLoaded||win.ActualHeight<1)return;
        var src=PresentationSource.FromVisual(win);if(src==null)return;
        var m=src.CompositionTarget.TransformToDevice;
        var area=WorkArea();
        sizing=true;
        try{
            if(win.Top+win.ActualHeight>area.Bottom||win.Top<area.Top)
                win.Top=Math.Max(area.Top,area.Bottom-win.ActualHeight-8);
            if(win.Left+win.ActualWidth>area.Right||win.Left<area.Left)
                win.Left=Math.Max(area.Left,Math.Min(area.Right-win.ActualWidth-8,win.Left));
            int radius=(int)Math.Round((small?60:42)*m.M11);
            var region=CreateRoundRectRgn(0,0,(int)Math.Round(win.ActualWidth*m.M11)+1,(int)Math.Round(win.ActualHeight*m.M22)+1,radius,radius);
            if(region!=IntPtr.Zero&&SetWindowRgn(hwnd,region,true)==0)DeleteObject(region);
        }finally{sizing=false;}
    }
    // Prefer the nearest free band on the current screen. Never activate or move the target.
    internal static Point FreeSpot(Rect screen,Rect current,Rect avoid){
        if(!current.IntersectsWith(avoid))return current.Location;
        var candidates=new[]{
            new Rect(current.X,screen.Top+8,current.Width,current.Height),
            new Rect(current.X,screen.Bottom-current.Height-8,current.Width,current.Height),
            new Rect(screen.Left+8,current.Y,current.Width,current.Height),
            new Rect(screen.Right-current.Width-8,current.Y,current.Width,current.Height)};
        return candidates.Where(r=>screen.Contains(r)&&!r.IntersectsWith(avoid))
            .OrderBy(r=>(r.Location-current.Location).LengthSquared).Select(r=>r.Location)
            .DefaultIfEmpty(current.Location).First();
    }
    async Task RevealGuideTarget(System.Drawing.Rectangle box){
        if(!barActive||!win.IsLoaded||closing)return;
        var src=PresentationSource.FromVisual(win);if(src==null)return;
        win.UpdateLayout();
        var m=src.CompositionTarget.TransformFromDevice;
        var avoid=new Rect(m.Transform(new Point(box.Left,box.Top)),m.Transform(new Point(box.Right,box.Bottom)));
        avoid.Inflate(12,24);
        var current=new Rect(win.Left,win.Top,win.ActualWidth,win.ActualHeight+40);
        var place=FreeSpot(WorkArea(),current,avoid);
        if(place==current.Location)return;
        win.Top=place.Y;win.Left=place.X;
        await Task.Delay(105);
    }
    void Modes(){
        if(Busy||hearing)return;
        var m=Menu(Btn("Mode"));
        Item(m,"Computer   ·   Take action",()=>ChangeMode("Screen"));
        Item(m,"Guide   ·   Explain and point only",()=>{ChangeMode("Guide");if(mode=="Guide")WatchMode(false);});
        Item(m,"Watch   ·   Tell me when something changes",()=>{ChangeMode("Guide");if(mode=="Guide")WatchMode(true);});
        Item(m,"Chat   ·   No desktop access",()=>ChangeMode("Talk"));
        Item(m,"Code   ·   Open coding workspace",()=>{ChangeMode("Code");if(mode=="Code")SwitchView(false);});
        m.Items.Add(new Separator());
        Item(m,"Start fresh",()=>New(mode));m.IsOpen=true;
    }
    void ChangeMode(string next){
        if(next==mode)return;
        string text=Goal.Text;
        var frame=Desktop?shot:null;
        New(next);if(mode!=next)return;
        if(frame!=null&&Desktop)Display(frame,null);
        Box("Prompt").Text=text;
        FocusComposer();
    }
    string ModeName{get{return mode=="Screen"?"Computer":mode=="Talk"?"Chat":watchRequested?"Watch":mode;}}
    void RefreshBar(){
        if(!barActive||closing||bar==null)return;
        win.Topmost=pinned&&!gameInFront&&(!Busy||mode!="Screen")&&!closing;
        bool idle=!Busy&&!hearing;
        Btn("Dismiss").IsEnabled=idle;
        string name=online?ShortModel(Engine.Model):"Connect Ollama";
        Bar<TextBlock>("Connection").Text=(online?"Local  ·  ":"")+name+"  ⌄";
        Bar<System.Windows.Shapes.Ellipse>("Beacon").SetResourceReference(System.Windows.Shapes.Shape.FillProperty,online?"Mint":"Gold");
        Btn("Model").ToolTip=online?Engine.Model+" on local Ollama":"Select a model or reconnect";
        Btn("Mode").Content=ModeName+"  ⌄";
        Bar<TextBlock>("Placeholder").Text=small?"Ask Skyfall  ·  "+ModeName:watchRequested?"What should I look for in this window?":mode=="Guide"?"Ask about the selected window…":mode=="Screen"?"What should I do on your computer?":mode=="Code"?"Describe a change to this file…":"Ask Skyfall anything…";
        Visible("Placeholder",Goal.Text.Length==0);
        Bar<TextBlock>("PickLabel").Text=Desktop?(target==null?"Choose window  ⌄":target.App+"  ⌄"):mode=="Code"?"Open editor":attachment==null?"Attach image":"Remove image";
        Btn("Pick").ToolTip=Desktop?(target==null?"Select an open window":target.ToString()):"Manage input";
        Btn("Access").Content=mode=="Screen"?(Auto?"Auto":"Review"):mode=="Guide"?"View only":mode=="Code"?"Open file":"New chat";
        Btn("Access").ToolTip=mode=="Screen"?B("Act").ToolTip:mode=="Guide"?"Guide cannot send input. Select a different mode to take action.":null;
        StyleButton(Btn("Access"),true,mode=="Screen"&&Auto);
        Btn("Follow").Content=following?"Live on":"Live";
        Btn("InkToggle").Content=showInk?"Ink on":"Ink off";
        Btn("Read").Content=spoken?"Voice on":"Voice off";
        Btn("Wake").Content=wakeEnabled?(wakeEar==null?"Wake paused":"Wake on"):"Wake";
        StyleButton(Btn("Wake"),wakeEnabled,true);StyleButton(Btn("Read"),spoken);
        StyleButton(Btn("Pin"),pinned);StyleButton(Btn("InkToggle"),showInk);StyleButton(Btn("Follow"),following,true);
        Visible("InkToggle",mode=="Guide"&&!watchRequested);Visible("Erase",ink!=null);
        Visible("Follow",Desktop&&target!=null&&!watchRequested);
        Visible("LiveChat",mode=="Talk");
        Btn("LiveChat").Content=Icon(liveChat?"\uE71A":"\uE720",liveChat?"End talk":"Talk live");
        AutomationProperties.SetName(Btn("LiveChat"),liveChat?"End talk":"Talk live");
        Btn("LiveChat").ToolTip=liveChat?"End this voice conversation":"Speak with Skyfall. Listening resumes after each reply. Esc ends it.";
        Btn("LiveChat").IsEnabled=liveChat||idle;
        StyleButton(Btn("LiveChat"),true,liveChat);
        Visible("Watch",mode=="Guide"&&ink==null);
        Btn("Watch").IsEnabled=idle;Btn("Watch").Content=watchRequested?(Busy?"Watching":"Watch next"):"Watch";
        StyleButton(Btn("Watch"),watchRequested,true);
        foreach(var s in new[]{"Mode","Model","Access","Pick","Follow","InkToggle","Wake","Studio","Fold","Read"})Btn(s).IsEnabled=idle;
        Btn("Record").IsEnabled=!Busy||voiceOn||CanInterrupt;
        Visible("Meter",hearing);
        if(!hearing)foreach(Border b in Bar<StackPanel>("Meter").Children)b.Height=4;
        bool interrupt=CanInterrupt||speaking&&!Busy;
        Btn("Record").Content=interrupt?"\uE720":hearing||voiceOn?"\uE71A":"\uE720";
        Btn("Record").ToolTip=interrupt?"Interrupt and speak":hearing||voiceOn?"End voice":"Talk to Skyfall";
        StyleButton(Btn("Record"),hearing||voiceOn,true);
        Btn("Submit").Content=StopButton||hearing&&voiceOn?"\uE71A":hearing?"\uE73E":"\uE74A";
        Btn("Submit").ToolTip=StopButton?"Stop":hearing&&voiceOn?"End voice":hearing?"Finish speaking":"Send";
        foreach(var s in new[]{"Submit","Record","Pin"})AutomationProperties.SetName(Btn(s),Btn(s).ToolTip.ToString());
        Btn("Submit").SetResourceReference(Control.BackgroundProperty,StopButton?"Danger":"Accent");
        Goal.IsReadOnly=hearing;
        Bar<TextBlock>("StopHint").Text=Busy||hearing||speaking||wakeEnabled?(hotkey?stopChord:"Esc")+" to stop":
            Desktop&&grabShortcut?"Ctrl + Alt + Space to select":showBarKey?"Ctrl + Alt + F to show":"Enter to send";
        Bar<StackPanel>("Contents").IsEnabled=pane=="Log"||idle;
        UpdateNav();BarMessage();
        if(small&&(!idle||checkedModels&&!online))Compact(false);
    }
    void BarMessage(){
        if(!barActive||closing)return;
        var status=Bar<TextBlock>("State");
        status.Text=lastState.Length>0?lastState:wakeEnabled?"Listening locally for “Hey Skyfall”":following?"Refreshing the window preview on this PC":"";
        Visible("State",status.Text.Length>0);
        if(status.Text.Length>0)status.ToolTip=status.Text;
    }
    void DismissResult(){
        if(Busy||hearing)return;
        if(Desktop&&shot!=null)ReleaseTarget();
        else Reply("");
    }
    void Reply(string text){
        latest=text??"";
        if(bar==null)return;
        var box=Bar<TextBox>("Response");
        bool preview=Desktop&&shot!=null;
        Btn("Dismiss").ToolTip=preview?"Release the selected window and close this reply":"Hide reply";
        AutomationProperties.SetName(Btn("Dismiss"),Btn("Dismiss").ToolTip.ToString());
        box.Text=latest.Length==0&&preview?shot.Title+"\n"+(following?"Live preview on this PC":Busy?"Checking this window…":"Selected window  ·  Click the image to enlarge"):latest;
        box.ScrollToHome();
        Visible("ThumbFrame",preview);Bar<Image>("Thumb").Source=preview?UI<Image>("Snapshot").Source:null;
        Visible("Result",latest!=""||preview);
    }
    void ShowBar(){
        if(Busy||hearing||closing)return;
        if(win.WindowState==WindowState.Minimized)win.WindowState=WindowState.Normal;
        SwitchView(true);Front();FocusComposer();
    }
}
}
