using System;
using System.Linq;
using System.Speech.Recognition;
using System.Speech.Synthesis;
using System.Windows;
using System.Windows.Controls;
namespace Skyfall {
partial class App {
    SpeechRecognitionEngine wakeEar;
    bool wakeEnabled,speaking;
    internal static SpeechRecognitionEngine WakeRecognizer(){
        var info=SpeechRecognitionEngine.InstalledRecognizers().FirstOrDefault(i=>i.Culture.TwoLetterISOLanguageName=="en");
        if(info==null)throw new InvalidOperationException("Install an English Windows speech recognizer to enable wake.");
        var current=new SpeechRecognitionEngine(info);
        try{
            var b=new GrammarBuilder{Culture=info.Culture};b.Append(new Choices("hey skyfall","stop skyfall"));
            current.LoadGrammar(new Grammar(b));
            return current;
        }catch{current.Dispose();throw;}
    }
    void SuspendWake(){
        var engine=wakeEar;wakeEar=null;
        if(engine!=null){
            try{engine.RecognizeAsyncCancel();}catch{}
            engine.Dispose();
        }
    }
    void StopWake(){
        wakeEnabled=false;SuspendWake();RefreshBar();
    }
    void ToggleWake(){
        if(wakeEnabled){StopWake();SetStatus("Wake listener off.");return;}
        if(Busy||hearing||closing)return;
        wakeEnabled=true;
        SetStatus("Listening locally for “Hey Skyfall”. Pause before speaking your request. Esc turns wake off.");
        ResumeWake();
    }
    void ResumeWake(){
        if(!wakeEnabled||wakeEar!=null||hearing||speaking||closing||voiceOn||interruptForVoice)return;
        try{
            var current=WakeRecognizer();wakeEar=current;
            current.SpeechRecognized+=(o,e)=>{
                var words=e.Result.Text;float confidence=e.Result.Confidence;
                win.Dispatcher.BeginInvoke(new Action(()=>{
                    if(!wakeEnabled||wakeEar!=current||closing||speaking||hearing)return;
                    if(words.Equals("stop skyfall",StringComparison.OrdinalIgnoreCase)&&confidence>=0.60f){Stop();return;}
                    if(Busy||confidence<0.78f||!words.Equals("hey skyfall",StringComparison.OrdinalIgnoreCase))return;
                    if(barActive&&small)Compact(false);
                    Front();FocusComposer();
                    Listen();
                }));
            };
            current.RecognizeCompleted+=(o,e)=>win.Dispatcher.BeginInvoke(new Action(()=>{
                if(current!=wakeEar||closing)return;
                StopWake();SetStatus("Wake listener stopped. Check your microphone before enabling it again.");
            }));
            current.SetInputToDefaultAudioDevice();current.RecognizeAsync(RecognizeMode.Multiple);
        }catch(Exception e){StopWake();SetStatus("Wake unavailable. "+e.Message);}
        RefreshBar();
    }
    void ResetVoice(){
        CancelPlayback();voiceOn=false;
        if(mouth!=null){var old=mouth;mouth=null;old.Dispose();}
        SetBusy(Busy);
        ResumeWake();
    }
    void SelectVoice(){
        var menu=Menu(Btn("Settings"));
        Item(menu,"System default",()=>{voiceName="";ResetVoice();SavePrefs();OpenPane("Settings");});
        try{
            using(var player=new SpeechSynthesizer()){
                foreach(var voice in player.GetInstalledVoices().Where(v=>v.Enabled)){
                    string name=voice.VoiceInfo.Name;
                    Item(menu,name,()=>{voiceName=name;ResetVoice();SavePrefs();OpenPane("Settings");});
                }
            }
        }catch{SetStatus("Couldn’t list installed Windows voices.");}
        menu.IsOpen=true;
    }
    void PreviewVoice(){
        if(Busy||hearing)return;
        bool previous=spoken;spoken=true;
        try{Say("Hello, I’m Skyfall. This is the voice I’ll use.");}finally{spoken=previous;Speaker();}
    }
}
}
