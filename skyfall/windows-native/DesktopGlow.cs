using System;
using System.Collections.Generic;
using System.Runtime.InteropServices;
using System.Threading;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Interop;
using System.Windows.Media;
using System.Windows.Media.Animation;
using System.Windows.Shapes;
using System.Windows.Threading;
using Screen=System.Windows.Forms.Screen;
using Pixel=System.Drawing.Point;
using Bounds=System.Drawing.Rectangle;

namespace Skyfall {
// Tracks displacement from the last agreed position, not keypresses or an input history.
// All agent cursor writes share this lock so they cannot be mistaken for human movement.
sealed class PointerLease {
    readonly object gate=new object();
    Pixel anchor;
    bool armed;
    internal static bool Displaced(Pixel start,Pixel now){
        long x=(long)now.X-start.X,y=(long)now.Y-start.Y;
        return x*x+y*y>12*12;
    }
    internal void Arm(){lock(gate){anchor=System.Windows.Forms.Cursor.Position;armed=true;}}
    internal void Suspend(){lock(gate)armed=false;}
    internal bool Moved{get{lock(gate)return armed&&Displaced(anchor,System.Windows.Forms.Cursor.Position);}}
    internal void Check(CancellationToken ct){
        ct.ThrowIfCancellationRequested();
        if(Moved)throw new InvalidOperationException("You moved the pointer. Skyfall stopped.");
    }
    internal void Move(Pixel p,CancellationToken ct){
        lock(gate){
            Check(ct);
            if(!Computer.SetCursorPos(p.X,p.Y))throw new InvalidOperationException("Windows declined the pointer move.");
            anchor=p;
        }
    }
}

// Four thin native surfaces leave the desktop centre completely uncovered.
// Only the top strip has room for the small, noninteractive status caption.
sealed class DesktopGlow : IDisposable {
    const int Style=-20, NoActivate=0x08000000, Transparent=0x20, Tool=0x80, Layered=0x80000;
    [DllImport("user32",EntryPoint="GetWindowLongW")] static extern int GetStyle(IntPtr h,int index);
    [DllImport("user32",EntryPoint="SetWindowLongW",SetLastError=true)] static extern int SetStyle(IntPtr h,int index,int value);
    [DllImport("user32")] static extern bool SetWindowPos(IntPtr h,IntPtr after,int x,int y,int width,int height,uint flags);
    readonly Window[] strips=new Window[4];
    readonly IntPtr[] handles=new IntPtr[4];
    readonly DispatcherTimer pulse;
    readonly Action takeBack;
    readonly string shortcut;
    readonly double scale;
    readonly IntPtr owner;
    Bounds monitor;
    IntPtr target,expected;
    string label;
    bool waiting,ended;
    TextBlock caption;
    internal readonly PointerLease Pointer=new PointerLease();
    internal bool Yielded{get;private set;}
    internal DesktopGlow(Window app,IntPtr host,string chord,Action onTakeBack){
        owner=host;shortcut=chord;takeBack=onTakeBack;
        scale=PresentationSource.FromVisual(app).CompositionTarget.TransformToDevice.M11;
        pulse=new DispatcherTimer(DispatcherPriority.Input,app.Dispatcher){Interval=TimeSpan.FromMilliseconds(50)};
        pulse.Tick+=Tick;
    }
    static Color Ink(string s){return (Color)ColorConverter.ConvertFromString(s);}
    static SolidColorBrush Solid(string s){return new SolidColorBrush(Ink(s));}
    static GradientStop G(string s,double p){return new GradientStop(Ink(s),p);}
    static FrameworkElement Strip(int side,bool paused,string activity,string chord,out TextBlock title){
        title=null;
        bool horizontal=side<2,reverse=side==1||side==3;
        var root=new Grid{IsHitTestVisible=false,ClipToBounds=true};
        var band=new Grid();
        if(horizontal){band.Height=18;band.VerticalAlignment=reverse?VerticalAlignment.Bottom:VerticalAlignment.Top;}
        else{band.Width=18;band.HorizontalAlignment=reverse?HorizontalAlignment.Right:HorizontalAlignment.Left;}
        var a=paused?"#FF925B":"#8276FF";
        var b=paused?"#FFD780":"#51E9FF";
        var c=paused?"#FFAF59":"#D496FF";
        var paint=new LinearGradientBrush{StartPoint=new Point(0,0),EndPoint=horizontal?new Point(1,0):new Point(0,1)};
        paint.GradientStops=new GradientStopCollection{G(side==1||side==3?b:a,0),G(c,.24),G(b,.57),G(a,.84),G(side==1||side==3?a:b,1)};
        var fade=new LinearGradientBrush{
            StartPoint=horizontal?new Point(0,reverse?1:0):new Point(reverse?1:0,0),
            EndPoint=horizontal?new Point(0,reverse?0:1):new Point(reverse?0:1,0),
            GradientStops=new GradientStopCollection{G("#FFFFFFFF",0),G("#E6FFFFFF",.12),G("#80FFFFFF",.24),G("#35FFFFFF",.50),G("#00FFFFFF",1)}
        };
        var light=new Rectangle{Fill=paint,OpacityMask=fade};
        band.Children.Add(light);
        var line=new Rectangle{Fill=paint};
        if(horizontal){line.Height=2;line.VerticalAlignment=band.VerticalAlignment;}
        else{line.Width=2;line.HorizontalAlignment=band.HorizontalAlignment;}
        band.Children.Add(line);
        if(!paused&&SystemParameters.ClientAreaAnimation){
            var breathe=new DoubleAnimation(.54,1,new Duration(TimeSpan.FromMilliseconds(1450))){
                EasingFunction=new SineEase{EasingMode=EasingMode.EaseInOut},AutoReverse=true,RepeatBehavior=RepeatBehavior.Forever
            };
            Timeline.SetDesiredFrameRate(breathe,18);light.BeginAnimation(UIElement.OpacityProperty,breathe);
        }
        root.Children.Add(band);
        if(side==0){
            var badge=new Border{HorizontalAlignment=HorizontalAlignment.Center,VerticalAlignment=VerticalAlignment.Top,
                Margin=new Thickness(0,6,0,0),Padding=new Thickness(13,5,13,6),CornerRadius=new CornerRadius(17),
                Background=Solid("#F70A1026"),BorderBrush=Solid(paused?"#FFC379":"#9B9DFF"),BorderThickness=new Thickness(1)};
            var row=new StackPanel{Orientation=Orientation.Horizontal};
            row.Children.Add(new Ellipse{Width=7,Height=7,Fill=Solid(b),Margin=new Thickness(0,0,8,0)});
            row.Children.Add(new TextBlock{Text="Skyfall",FontWeight=FontWeights.SemiBold,Foreground=Brushes.White,FontSize=13});
            title=new TextBlock{Text=activity,FontSize=13,MaxWidth=220,TextTrimming=TextTrimming.CharacterEllipsis,
                Foreground=Solid(paused?"#FFD796":"#D6DFFF"),Margin=new Thickness(10,0,12,0)};
            row.Children.Add(title);
            row.Children.Add(new Border{Width=1,Margin=new Thickness(0,1,11,1),Background=Solid("#525979")});
            row.Children.Add(new TextBlock{Text=(paused?"":"Move mouse or ")+chord+" to stop",FontSize=12,VerticalAlignment=VerticalAlignment.Center,Foreground=Solid("#DCE2FF")});
            badge.Child=row;root.Children.Add(badge);
        }
        return root;
    }
    internal static Bounds[] Regions(Bounds r,double scale){
        int edge=(int)Math.Ceiling(18*scale),top=(int)Math.Ceiling(42*scale);
        return new[]{new Bounds(r.X,r.Y,r.Width,top),new Bounds(r.X,r.Bottom-edge,r.Width,edge),
            new Bounds(r.X,r.Y,edge,r.Height),new Bounds(r.Right-edge,r.Y,edge,r.Height)};
    }
    void Place(){
        var r=Regions(monitor,scale);
        for(int i=0;i<4;i++){
            var h=handles[i];
            if(!SetWindowPos(h,new IntPtr(-1),r[i].X,r[i].Y,r[i].Width,r[i].Height,0x0010))
                throw new InvalidOperationException("Cannot position the desktop indicator. Control stopped.");
        }
    }
    internal bool Passive(){
        foreach(var h in handles){
            int flags=NoActivate|Transparent|Tool|Layered;
            if(h==IntPtr.Zero||(GetStyle(h,Style)&flags)!=flags)return false;
        }
        return true;
    }
    internal static void ShowPassive(Window window){
        var h=new WindowInteropHelper(window).EnsureHandle();
        const int flags=NoActivate|Transparent|Tool;
        SetStyle(h,Style,GetStyle(h,Style)|flags);
        window.Show();
        if((GetStyle(h,Style)&(flags|Layered))!=(flags|Layered)){
            window.Close();throw new InvalidOperationException("Windows could not make the highlight click-through.");
        }
    }
    void Show(bool paused){
        for(int i=0;i<4;i++){
            TextBlock text;
            var content=Strip(i,paused,label,shortcut,out text);
            if(i==0)caption=text;
            if(strips[i]!=null){strips[i].Content=content;continue;}
            var r=Regions(monitor,scale)[i];
            var w=strips[i]=new Window{Title="Skyfall control indicator",WindowStyle=WindowStyle.None,ResizeMode=ResizeMode.NoResize,
                WindowStartupLocation=WindowStartupLocation.Manual,AllowsTransparency=true,Background=Brushes.Transparent,
                ShowInTaskbar=false,ShowActivated=false,Focusable=false,IsHitTestVisible=false,Topmost=true,
                Width=r.Width/scale,Height=r.Height/scale,Left=r.X/scale,Top=r.Y/scale,Content=content};
            var h=handles[i]=new WindowInteropHelper(w).EnsureHandle();
            SetStyle(h,Style,GetStyle(h,Style)|NoActivate|Transparent|Tool);
            w.Show();
        }
        if(!Passive())throw new InvalidOperationException("Windows could not show a click-through control indicator. Control stopped.");
        Place();
    }
    internal void Begin(){
        target=owner;monitor=Screen.FromHandle(owner).Bounds;label="Choosing an app";
        Show(false);Pointer.Arm();expected=owner;pulse.Start();
#if TEST
        if(LiveChecks.Interrupt)System.IO.File.AppendAllText("interruption-check.txt","Visible: "+Array.TrueForAll(strips,w=>w.IsVisible)+"; passive: "+Passive()+"\n");
        if(LiveChecks.Restricted)System.IO.File.AppendAllText("indicator-check.txt","Started: "+Passive()+" (all four edges click-through, nonactivating, layered); foreground intact: "+(Computer.GetForegroundWindow()==owner)+"\n");
#endif
    }
    internal void Phase(IntPtr window,string text,bool watchFocus){
        if(ended)return;
        target=window==IntPtr.Zero?owner:window;label=text;
        expected=watchFocus?target:IntPtr.Zero;
        if(waiting){waiting=false;Pointer.Arm();Show(false);}
        var r=Screen.FromHandle(target).Bounds;if(r!=monitor){monitor=r;Place();}
        caption.Text=label;
#if TEST
        if(LiveChecks.Restricted)System.IO.File.AppendAllText("indicator-check.txt","Active: "+text+"\n");
#endif
    }
    internal void Review(){
        if(ended)return;
        waiting=true;Pointer.Suspend();expected=IntPtr.Zero;label="Waiting for your review";
        target=owner;monitor=Screen.FromHandle(owner).Bounds;Show(true);
#if TEST
        if(LiveChecks.Restricted)System.IO.File.AppendAllText("indicator-check.txt","Waiting for review; passive: "+Passive()+"\n");
#endif
    }
    void Tick(object sender,EventArgs e){
        if(ended)return;
        try{
            var fg=Computer.GetForegroundWindow();
            if(!waiting&&(Pointer.Moved||(expected!=IntPtr.Zero&&fg!=expected))){
#if TEST
                if(LiveChecks.Interrupt)System.IO.File.AppendAllText("interruption-check.txt","Pointer takeover: "+Pointer.Moved+"; focus changed: "+(fg!=expected)+"\n");
#endif
                Yielded=true;takeBack();return;
            }
            var r=Screen.FromHandle(target).Bounds;if(r!=monitor){monitor=r;Place();}
        }catch{Yielded=true;takeBack();}
    }
    public void Dispose(){
        if(ended)return;
        ended=true;pulse.Stop();pulse.Tick-=Tick;Pointer.Suspend();
        foreach(var w in strips)if(w!=null){w.Content=null;w.Close();}
#if TEST
        if(LiveChecks.Interrupt)System.IO.File.AppendAllText("interruption-check.txt","All edges closed: "+Array.TrueForAll(strips,w=>w==null||!w.IsVisible)+"\n");
        if(LiveChecks.Restricted)System.IO.File.AppendAllText("indicator-check.txt","Removed: "+Array.TrueForAll(strips,w=>w==null||!w.IsVisible)+"; user takeover: "+Yielded+"\n");
#endif
    }
#if TEST
    internal static Grid Preview(bool paused){
        var grid=new Grid();
        for(int i=0;i<4;i++){
            TextBlock t;
            grid.Children.Add(Strip(i,paused,paused?"Waiting for your review":"Step 2  ·  Checking Skyfall Lab","Ctrl + Alt + S",out t));
        }
        return grid;
    }
#endif
}
}
