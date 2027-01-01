using System;
using System.Collections.Generic;
using System.Drawing;
using System.Linq;
using System.Text.RegularExpressions;
using System.Threading;
using System.Threading.Tasks;
using System.Windows.Automation;

namespace Skyfall {
// Windows presents Xbox as a native app with an embedded web renderer. The
// title-bar input lives in a child process. Pin every observation to the
// registered package, the exact top-level window and a native hit in its child.
static partial class Computer {
    internal static Target OpenXbox(Target app,CancellationToken token){
        if(app==null||app.Product!="Xbox")throw new InvalidOperationException("Select the Xbox app.");
        if(app.Launch!=null)app=Switch(app,token);
        else BringForward(app,token);
        if(!Windows().Any(t=>WindowsApps.SameWindow(app,t)))throw new InvalidOperationException("The Xbox window changed.");
        XboxBounds(app);
        return app;
    }
    static Rectangle XboxBounds(Target app){
        Check(app);
        if(app.Product!="Xbox"||GetForegroundWindow()!=app.Handle||
            !string.Equals(Title(app.Handle),"Xbox",StringComparison.OrdinalIgnoreCase))
            throw new InvalidOperationException("Xbox isn’t the active game window. I stopped.");
        return Bounds(app);
    }
    static bool XboxHit(Target w,Point point,int process){
        uint pid;
        var child=WindowFromPoint(point);
        return child!=IntPtr.Zero&&GetAncestor(child,2)==w.Handle&&GetWindowThreadProcessId(child,out pid)!=0&&process>0&&pid==process;
    }
    static Rectangle AreaOf(AutomationElement e){
        var b=e.Current.BoundingRectangle;
        if(b.IsEmpty||b.Width<2||b.Height<2)return Rectangle.Empty;
        return Rectangle.FromLTRB((int)Math.Ceiling(b.Left),(int)Math.Ceiling(b.Top),(int)b.Right,(int)b.Bottom);
    }
    static AutomationElement HitAt(Point p){
        return AutomationElement.FromPoint(new System.Windows.Point(p.X,p.Y));
    }
    static bool VisibleXboxControl(AutomationElement e){
        return e!=null&&!e.Current.IsOffscreen&&!e.Current.IsPassword&&e.Current.IsEnabled;
    }
    static bool IsSearch(AutomationElement e){
        return e!=null&&e.Current.IsKeyboardFocusable&&!e.Current.IsOffscreen&&
            XboxCatalog.SearchField(e.Current.ControlType==ControlType.Edit?"Edit":"",e.Current.Name,e.Current.IsEnabled,e.Current.IsPassword);
    }
    static void XboxInput(Target w,Rectangle bounds,Point point,int process,PointerLease pointer,CancellationToken ct){
        if(bounds!=XboxBounds(w)||!bounds.Contains(point)||!XboxHit(w,point,process)||InputHeld())
            throw new InvalidOperationException("Xbox moved, was covered or another input was held. I stopped.");
        pointer.Check(ct);
    }
    static AutomationElement SearchBox(Target w){
        var bounds=XboxBounds(w);
        var root=AutomationElement.FromHandle(w.Handle);
        var candidates=root.FindAll(TreeScope.Descendants,new AndCondition(
            new PropertyCondition(AutomationElement.ControlTypeProperty,ControlType.Edit),
            new PropertyCondition(AutomationElement.NameProperty,XboxCatalog.Search)));
        if(candidates.Count!=1||!IsSearch(candidates[0]))return null;
        var edit=candidates[0];
        var rect=AreaOf(edit);
        var p=At(rect,500,500);
        if(rect.IsEmpty||!bounds.Contains(rect)||p.Y>bounds.Top+bounds.Height/4||!XboxHit(w,p,edit.Current.ProcessId))return null;
        if(!SameEdit(edit,p))return null;
        return edit;
    }
    static bool SameEdit(AutomationElement edit,Point point){
        var hit=HitAt(point);
        // WebView can re-create accessibility nodes during a layout pass.
        // Require the same unique named edit, renderer and screen rectangle.
        return IsSearch(hit)&&IsSearch(edit)&&hit.Current.ProcessId==edit.Current.ProcessId&&
            AreaOf(hit)==AreaOf(edit)&&AreaOf(edit).Contains(point);
    }
    static ValuePattern SearchValue(AutomationElement edit){
        object pattern;
        if(!IsSearch(edit)||!edit.Current.HasKeyboardFocus||
            !Automation.Compare(edit,AutomationElement.FocusedElement)||
            !edit.TryGetCurrentPattern(ValuePattern.Pattern,out pattern)||((ValuePattern)pattern).Current.IsReadOnly)
            throw new InvalidOperationException("The game search field lost focus. No further input sent.");
        return (ValuePattern)pattern;
    }
    // Xbox sometimes misses down/up delivered in one Windows input packet.
    // Release the same key even when cancellation arrives during that frame.
    static void SubmitGameSearch(){
        var enter=new[]{new KeyInput{type=1,vk=13}};
        if(SendInput(1,enter,40)!=1)throw new InvalidOperationException("Windows declined the game search.");
        try{Thread.Sleep(55);}
        finally{
            enter[0].flags=2;
            if(SendInput(1,enter,40)!=1)throw new InvalidOperationException("Windows couldn’t release Enter. Check the keyboard.");
        }
    }
    static bool MenuReady(Target w,AutomationElement edit,string game){
        var area=AreaOf(edit);
        var menu=AutomationElement.FromHandle(w.Handle).FindAll(TreeScope.Descendants,
            new PropertyCondition(AutomationElement.ControlTypeProperty,ControlType.Window));
        foreach(AutomationElement popup in menu){
            var r=AreaOf(popup);
            if(!VisibleXboxControl(popup)||popup.Current.ProcessId!=edit.Current.ProcessId||
                r.Top<area.Bottom||r.Top>area.Bottom+area.Height*2||!r.Contains(area.Left+area.Width/2,r.Top))continue;
            var hit=popup.FindFirst(TreeScope.Descendants,new OrCondition(
                new PropertyCondition(AutomationElement.NameProperty,"Press Enter to search"),
                new PropertyCondition(AutomationElement.NameProperty,game,PropertyConditionFlags.IgnoreCase)));
            if(hit!=null&&!hit.Current.IsOffscreen)return true;
        }
        return false;
    }
    internal static bool SearchXbox(Target w,string game,PointerLease pointer,CancellationToken ct){
        if(!XboxRequest.Valid(game))throw new InvalidOperationException("Please specify the exact game title.");
        AutomationElement edit=null;
        for(int i=0;i<16;i++){
            pointer.Check(ct);
            try{edit=SearchBox(w);}catch(ElementNotAvailableException){}
            if(edit!=null)break;
            Thread.Sleep(300);
        }
        if(edit==null)return false;
        var box=XboxBounds(w);
        var point=At(AreaOf(edit),500,500);
        int process=edit.Current.ProcessId;
        XboxInput(w,box,point,process,pointer,ct);
        pointer.Move(point,ct);
        Thread.Sleep(60);
        if(!SameEdit(edit,point)||System.Windows.Forms.Cursor.Position!=point)
            throw new InvalidOperationException("The game search field changed. I stopped.");
        XboxInput(w,box,point,process,pointer,ct);
        mouse_event(2,0,0,0,UIntPtr.Zero);mouse_event(4,0,0,0,UIntPtr.Zero);
        for(int i=0;i<10&&!edit.Current.HasKeyboardFocus;i++){ct.ThrowIfCancellationRequested();Thread.Sleep(65);}
        var value=SearchValue(edit);
        XboxInput(w,box,point,process,pointer,ct);
        value.SetValue(game);
        // A UIA value change can precede the search handler's new query.
        // Wait for Xbox's own menu, then verify both the edit and its value.
        bool ready=false;
        for(int n=0;n<10&&!ready;n++){
            Thread.Sleep(n==0?370:180);pointer.Check(ct);
            if(SearchValue(edit).Current.Value!=game)continue;
            try{ready=MenuReady(w,edit,game);}catch(ElementNotAvailableException){}
        }
        for(int attempt=0;attempt<2;attempt++){
            // When Xbox absorbs Enter during a refresh, retry only while the same
            // search popup is still open on the same unchanged, focused query.
            // A closed popup never authorizes a second Enter on the next page.
            if(!XboxCatalog.Submit(attempt,ready,SameEdit(edit,point),game,SearchValue(edit).Current.Value))
                throw new InvalidOperationException("I couldn’t verify the Xbox search suggestions for that title. No selection made.");
            XboxInput(w,box,point,process,pointer,ct);
            SubmitGameSearch();
            Thread.Sleep(520);pointer.Check(ct);
            try{
                if(!edit.Current.HasKeyboardFocus||!MenuReady(w,edit,game))return true;
                Thread.Sleep(320);pointer.Check(ct);
                ready=edit.Current.HasKeyboardFocus&&MenuReady(w,edit,game);
                if(!ready)return true;
            }catch(ElementNotAvailableException){return true;}
        }
        throw new InvalidOperationException("Xbox kept the search menu open. I stopped without selecting anything.");
    }
    // Read only the label strip of an exact-name Xbox result, on this PC.
    static string CardWords(Target w,AutomationElement link){
        var picture=link.FindFirst(TreeScope.Descendants,new PropertyCondition(AutomationElement.ControlTypeProperty,ControlType.Image));
        if(picture==null||!XboxCatalog.Title(picture.Current.Name,link.Current.Name))return "";
        var rect=AreaOf(link);var cover=AreaOf(picture);
        if(!rect.Contains(cover)||cover.Height<rect.Height/3||rect.Width>1400||rect.Height>1200)return "";
        var strip=Rectangle.FromLTRB(rect.Left,cover.Bottom,rect.Right,rect.Bottom);
        if(strip.Height<28||strip.Width<120||strip.Height>420||!XboxBounds(w).Contains(strip))return "";
        int process=link.Current.ProcessId;
        Func<bool> visible=()=>{
            if(!XboxBounds(w).Contains(strip)||rect!=AreaOf(link))return false;
            for(int x=0;x<strip.Width;x+=28)for(int y=0;y<strip.Height;y+=22)
                if(!XboxHit(w,new Point(strip.X+x,strip.Y+y),process))return false;
            return true;
        };
        if(!visible())return "";
        using(var image=new Bitmap(strip.Width,strip.Height,System.Drawing.Imaging.PixelFormat.Format32bppArgb)){
            using(var g=Graphics.FromImage(image))g.CopyFromScreen(strip.Location,Point.Empty,image.Size);
            if(!visible())return "";
            return ReadLabel(image);
        }
    }
    static string ReadLabel(Bitmap image){
        var ocr=global::Windows.Media.Ocr.OcrEngine.TryCreateFromUserProfileLanguages();
        if(ocr==null)throw new InvalidOperationException("Windows text recognition is unavailable. I left the Xbox search results open.");
        var rect=new Rectangle(Point.Empty,image.Size);
        var data=image.LockBits(rect,System.Drawing.Imaging.ImageLockMode.ReadOnly,image.PixelFormat);
        byte[] pixels=new byte[4*rect.Width*rect.Height];
        try{System.Runtime.InteropServices.Marshal.Copy(data.Scan0,pixels,0,pixels.Length);}
        finally{image.UnlockBits(data);}
        using(var writer=new global::Windows.Storage.Streams.DataWriter()){
            writer.WriteBytes(pixels);
            using(var bmp=global::Windows.Graphics.Imaging.SoftwareBitmap.CreateCopyFromBuffer(writer.DetachBuffer(),
                global::Windows.Graphics.Imaging.BitmapPixelFormat.Bgra8,image.Width,image.Height,global::Windows.Graphics.Imaging.BitmapAlphaMode.Ignore)){
                var op=ocr.RecognizeAsync(bmp);
                var status=(global::Windows.Foundation.IAsyncInfo)op;
                try{
                    for(int i=0;i<120&&status.Status==global::Windows.Foundation.AsyncStatus.Started;i++)Thread.Sleep(15);
                    if(status.Status==global::Windows.Foundation.AsyncStatus.Started){status.Cancel();return "";}
                    return status.Status==global::Windows.Foundation.AsyncStatus.Completed?op.GetResults().Text:"";
                }finally{if(status.Status!=global::Windows.Foundation.AsyncStatus.Started)status.Close();}
            }
        }
    }
    sealed class GameLink {
        internal AutomationElement Link,Tab;
        internal Rectangle Window,Box;
        internal string Id;
    }
    static bool SelectedTab(AutomationElement e){
        object value;
        return VisibleXboxControl(e)&&e.Current.ControlType==ControlType.TabItem&&
            Regex.IsMatch(e.Current.Name,@"^Games(?: \d+\+?)?$",RegexOptions.IgnoreCase)&&
            e.TryGetCurrentPattern(SelectionItemPattern.Pattern,out value)&&((SelectionItemPattern)value).Current.IsSelected;
    }
    static string CardId(AutomationElement e,string game){
        object v;
        if(!VisibleXboxControl(e)||e.Current.ControlType!=ControlType.Hyperlink||!XboxCatalog.Title(e.Current.Name,game)||
            !e.TryGetCurrentPattern(ValuePattern.Pattern,out v))return null;
        var raw=((ValuePattern)v).Current.Value;
        return XboxCatalog.ProductId(raw);
    }
    static GameLink XboxResult(Target w,string game,CancellationToken ct){
        var bounds=XboxBounds(w);
        var root=AutomationElement.FromHandle(w.Handle);
        var items=root.FindAll(TreeScope.Descendants,new OrCondition(
            new PropertyCondition(AutomationElement.ControlTypeProperty,ControlType.TabItem),
            new AndCondition(new PropertyCondition(AutomationElement.ControlTypeProperty,ControlType.Hyperlink),
                new PropertyCondition(AutomationElement.NameProperty,game,PropertyConditionFlags.IgnoreCase))));
        var tabs=items.Cast<AutomationElement>().Where(SelectedTab).ToList();
        if(tabs.Count!=1)return null;
        var tab=tabs[0];var bar=AreaOf(tab);
        var cards=new List<GameLink>();
        foreach(AutomationElement e in items){
            ct.ThrowIfCancellationRequested();
            var id=CardId(e,game);
            if(id==null)continue;
            var area=AreaOf(e);
            if(!bounds.Contains(area)||area.Top<=bar.Bottom||area.Width<120||area.Height<90)continue;
            if(!XboxHit(w,At(area,500,300),e.Current.ProcessId))continue;
            var label=CardWords(w,e);
            if(XboxCatalog.Labels(label,game))cards.Add(new GameLink{Link=e,Id=id,Tab=tab,Window=bounds,Box=area});
        }
        if(cards.Count>1)throw new InvalidOperationException("Several Xbox games match that title. I stopped on the results.");
        return cards.FirstOrDefault();
    }
    internal static bool OpenGame(Target w,string game,PointerLease pointer,CancellationToken ct){
        GameLink card=null;
        for(int i=0;i<8&&card==null;i++){
            pointer.Check(ct);
            try{card=XboxResult(w,game,ct);}catch(ElementNotAvailableException){}
            if(card==null)Thread.Sleep(325);
        }
        if(card==null)return false;
        var p=At(card.Box,500,300);
        int pid=card.Link.Current.ProcessId;
        XboxInput(w,card.Window,p,pid,pointer,ct);
        object action;
        if(!card.Link.TryGetCurrentPattern(InvokePattern.Pattern,out action)||!SelectedTab(card.Tab)||
            !XboxCatalog.Labels(CardWords(w,card.Link),game)||
            CardId(card.Link,game)!=card.Id||card.Box!=AreaOf(card.Link))
            throw new InvalidOperationException("The game result changed. I stopped before opening it.");
        XboxInput(w,card.Window,p,pid,pointer,ct);
        ((InvokePattern)action).Invoke();
        return true;
    }
    // Last stage is deliberately read-only. Require the selected Details tab,
    // the requested title, and one visible primary control in its header.
    static XboxPage Detail(Target w,string game){
        var bounds=XboxBounds(w);
        var root=AutomationElement.FromHandle(w.Handle);
        var match=new OrCondition(XboxCatalog.Actions.Concat(new[]{game,"You own this","Details"})
            .Select(label=>(Condition)new PropertyCondition(AutomationElement.NameProperty,label,PropertyConditionFlags.IgnoreCase)).ToArray());
        var controls=new List<ControlInfo>();bool details=false;
        foreach(AutomationElement e in root.FindAll(TreeScope.Descendants,match)){
            var a=e.Current;
            if(a.IsPassword||a.IsOffscreen||!a.IsEnabled)continue;
            var type=a.ControlType;
            if(type==ControlType.TabItem&&a.Name=="Details"){
                object selected;
                details=e.TryGetCurrentPattern(SelectionItemPattern.Pattern,out selected)&&((SelectionItemPattern)selected).Current.IsSelected;
                continue;
            }
            string role=type==ControlType.Button?"Button":type==ControlType.Text?"Text":type==ControlType.ListItem?"ListItem":null;
            if(role==null)continue;
            var rect=AreaOf(e);
            if(rect.IsEmpty||!bounds.Contains(rect)||!XboxHit(w,At(rect,500,500),a.ProcessId))continue;
            controls.Add(new ControlInfo{Name=a.Name,Role=role,Box=rect});
        }
        return details&&XboxBounds(w)==bounds?XboxCatalog.Describe(game,controls):null;
    }
    internal static XboxPage ReadGame(Target w,string game,CancellationToken token){
        XboxPage previous=null;
        for(int i=0;i<13;i++){
            token.ThrowIfCancellationRequested();
            Thread.Sleep(i==0?360:230);
            if(GetForegroundWindow()!=w.Handle){previous=null;continue;}
            XboxPage seen=null;
            try{seen=Detail(w,game);}catch(ElementNotAvailableException){}
            if(seen!=null&&previous!=null&&seen.Message==previous.Message&&seen.Header==previous.Header)return seen;
            previous=seen;
        }
        return null;
    }
}

partial class App {
    // A slow accessibility provider must not leave a worker with a live input lease.
    static async Task<T> XboxStage<T>(Func<CancellationToken,T> work,int timeout,CancellationToken token){
        using(var limit=CancellationTokenSource.CreateLinkedTokenSource(token)){
            try{
                var ct=limit.Token;
                var result=Task.Run(()=>work(ct),ct);
                if(await Task.WhenAny(result,Task.Delay(timeout,ct))==result)return await result;
                token.ThrowIfCancellationRequested();
                throw new TimeoutException("Xbox took too long to respond. Check its window before retrying.");
            }finally{limit.Cancel();}
        }
    }
    void XboxProgress(string message){
        AddBubble("action",(++stepCount)+". "+message);
    }
    async Task<string> XboxTask(TaskWindows access,string game,CancellationToken token){
        var catalog=Computer.Catalog(null);
        var first=access.FirstStep(catalog,false);
        if(first==null||first.Destination==null)return first==null?"I couldn’t find Xbox.":first.Reason;
        var destination=first.Destination;
        if(!access.Named(destination,catalog))return "Select one Xbox window to continue.";
        bool review=!Auto||control.Pointer.ReviewNeeded;
        if(review&&!await Confirm("Bring the Xbox app forward?","Open Xbox",token))return "Stopped before opening Xbox.";
        if(shot!=null||target!=null)ReleaseTarget();
        token.ThrowIfCancellationRequested();
        Phase(destination,"Opening Xbox");
        control.ClearHeader();
        var w=await Task.Run(()=>Computer.OpenXbox(destination,token),token);
        token.ThrowIfCancellationRequested();
        leaveAppInFront=true;
        XboxProgress(destination.Launch==null?"Switch to Xbox":"Open Xbox");
        if(game==null)return "Xbox is open.";
        if(review){
            if(!await Confirm("Search the Xbox game catalog for “"+game+"”?","Search",token))return "Stopped before searching.";
            Phase(w,"Returning to Xbox");
            await Task.Run(()=>Computer.OpenXbox(w,token),token);
        }
        Phase(w,"Searching Xbox",true);
        var pointer=control.Pointer;
        await Task.Delay(250,token);
        if(!await XboxStage(ct=>Computer.SearchXbox(w,game,pointer,ct),15000,token))
            return "I couldn’t verify the game search box. I stopped in Xbox.";
        XboxProgress("Search the Xbox catalog for "+game);
        if(review){
            if(!await Confirm("Open the verified game page for “"+game+"”? I’ll stop before its main button.","Show game",token))
                return "Stopped on the search results.";
            Phase(w,"Returning to Xbox");
            await Task.Run(()=>Computer.OpenXbox(w,token),token);
        }
        Phase(w,"Checking editions",true);
        if(!await XboxStage(ct=>Computer.OpenGame(w,game,pointer,ct),13000,token))
            return "I couldn’t verify a single owned or free game called “"+game+"”. I stopped in Xbox.";
        token.ThrowIfCancellationRequested();
        // The last possible input was the verified product hyperlink. End the
        // pointer lease before waiting for the new page to load.
        control.Dispose();
        XboxProgress("Open the exact game listing");
        SetStatus("Checking the game page…");
        var page=await XboxStage(ct=>Computer.ReadGame(w,game,ct),9000,token);
        if(page==null)return "I opened the "+game+" result but couldn’t verify its main button. I stopped there.";
        XboxProgress("Verify the title and main button");
        if(barActive&&pinned&&Computer.GetForegroundWindow()==w.Handle){
            Reply(page.Message);
            await RevealGuideTarget(page.Header);
        }
        return page.Message;
    }
}
}
