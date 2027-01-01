using System;
using System.Collections;
using System.Collections.Generic;
using System.IO;
using System.IO.Compression;
using System.Linq;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Security.Cryptography;
using System.Text;
using System.Threading;
using Map=System.Collections.Generic.Dictionary<string,object>;

namespace Skyfall {
sealed class Utterance {
    internal string Text="";
    internal float Confidence;
}
// The optional runtime and language data are fixed at build time. No install,
// environment changes, Python interpreter, downloads or network speech calls.
static class LocalSpeech {
    const string Lib="libvosk.dll";
    const CallingConvention C=CallingConvention.Cdecl;
    static readonly Assembly Assembly=typeof(LocalSpeech).Assembly;
    static readonly object gate=new object();
    static IntPtr library,model;
    internal static bool Included {get{return Assembly.GetManifestResourceNames().Contains("VoiceRuntime");}}
    internal static bool Ready {get{return model!=IntPtr.Zero;}}
    static string Base {
        get{
#if TEST
            return Path.Combine(AppDomain.CurrentDomain.BaseDirectory,"voice-qa");
#else
            return Path.Combine(Engine.Data,"Speech","vosk-0.3.45-en-0.15");
#endif
        }
    }
    static byte[] Digest(Stream data){
        using(var hash=SHA256.Create())return hash.ComputeHash(data);
    }
    static bool Matches(string path,byte[] digest){
        if(!File.Exists(path))return false;
        using(var f=File.OpenRead(path))return Digest(f).SequenceEqual(digest);
    }
    static void Materialize(string resource,string prefix,string[] names,CancellationToken ct){
        using(var stream=Assembly.GetManifestResourceStream(resource))
        using(var zip=new ZipArchive(stream,ZipArchiveMode.Read)){
            foreach(var name in names){
                ct.ThrowIfCancellationRequested();
                var item=zip.GetEntry(prefix+name);
                if(item==null)throw new InvalidDataException("Incomplete speech resources.");
                // Use only the expected paths below, never names supplied by the archive.
                string path=Path.Combine(Base,name.Replace('/','\\'));
                byte[] expected;
                using(var from=item.Open())expected=Digest(from);
                if(Matches(path,expected))continue;
                if(File.Exists(path))throw new IOException("Existing speech data differs. Choose Windows dictation or move the old speech folder first.");
                Directory.CreateDirectory(Path.GetDirectoryName(path));
                string tmp=path+"."+Guid.NewGuid().ToString("N")+".tmp";
                try{
                    using(var from=item.Open())using(var to=new FileStream(tmp,FileMode.CreateNew,FileAccess.Write,FileShare.None))from.CopyTo(to);
                    if(!Matches(tmp,expected))throw new IOException("Speech component check failed.");
                    try{File.Move(tmp,path);}catch(IOException){if(!Matches(path,expected))throw;}
                }finally{if(File.Exists(tmp))File.Delete(tmp);}
            }
        }
    }
    [DllImport("kernel32.dll",CharSet=CharSet.Unicode,SetLastError=true)]
    static extern IntPtr LoadLibraryEx(string absolutePath,IntPtr file,uint flags);
    [DllImport(Lib,CallingConvention=C)]static extern void vosk_set_log_level(int level);
    [DllImport(Lib,CallingConvention=C)]static extern IntPtr vosk_model_new(byte[] path);
    [DllImport(Lib,CallingConvention=C)]static extern IntPtr vosk_recognizer_new(IntPtr m,float rate);
    [DllImport(Lib,CallingConvention=C)]static extern void vosk_recognizer_set_words(IntPtr r,int enabled);
    [DllImport(Lib,CallingConvention=C)]static extern int vosk_recognizer_accept_waveform(IntPtr r,byte[] data,int size);
    [DllImport(Lib,CallingConvention=C)]static extern IntPtr vosk_recognizer_partial_result(IntPtr r);
    [DllImport(Lib,CallingConvention=C)]static extern IntPtr vosk_recognizer_result(IntPtr r);
    [DllImport(Lib,CallingConvention=C)]static extern IntPtr vosk_recognizer_final_result(IntPtr r);
    [DllImport(Lib,CallingConvention=C)]static extern void vosk_recognizer_free(IntPtr r);
    internal static void Prepare(CancellationToken ct){
        lock(gate){
            if(Ready)return;
            if(!Included)throw new InvalidOperationException("This build uses Windows dictation.");
            const string folder="vosk-model-small-en-us-0.15";
            Materialize("VoiceRuntime","vosk/",new[]{"libgcc_s_seh-1.dll","libstdc++-6.dll","libwinpthread-1.dll",Lib},ct);
            Materialize("EnglishModel",folder+"/",new[]{"am/final.mdl","conf/model.conf","conf/mfcc.conf",
                "graph/disambig_tid.int","graph/HCLr.fst","graph/Gr.fst","graph/phones/word_boundary.int",
                "ivector/splice.conf","ivector/final.dubm","ivector/global_cmvn.stats","ivector/final.ie",
                "ivector/online_cmvn.conf","ivector/final.mat","README"},ct);
            ct.ThrowIfCancellationRequested();
            // Restrict transitive runtime dependencies to its folder and Windows System32.
            if(library==IntPtr.Zero)library=LoadLibraryEx(Path.Combine(Base,Lib),IntPtr.Zero,0x100|0x800);
            if(library==IntPtr.Zero)throw new InvalidOperationException("The x64 speech library is unavailable.");
            vosk_set_log_level(-1);
            // The acoustic model lives until process exit, shared across utterances.
            model=vosk_model_new(Encoding.UTF8.GetBytes(Base+"\0"));
            if(!Ready)throw new InvalidOperationException("Unable to load the offline English model.");
        }
    }
    static Map Decode(IntPtr p){
        if(p==IntPtr.Zero)throw new InvalidOperationException("Speech recognition returned no result.");
        int count=0;
        while(count<262144&&Marshal.ReadByte(p,count)!=0)count++;
        if(count==262144)throw new InvalidDataException("Speech response is too long.");
        var data=new byte[count];Marshal.Copy(p,data,0,count);
        return Engine.Parse(Encoding.UTF8.GetString(data));
    }
    static Utterance Final(IntPtr data){
        var result=Decode(data);
        object words;float sum=0,min=1;int n=0;
        if(result.TryGetValue("result",out words)&&words is IEnumerable)
            foreach(var word in (IEnumerable)words){
                object value;var item=word as Map;if(item==null||!item.TryGetValue("conf",out value))continue;
                float c=Math.Max(0,Math.Min(1,Convert.ToSingle(value,System.Globalization.CultureInfo.InvariantCulture)));
                sum+=c;min=Math.Min(min,c);n++;
            }
        return new Utterance{Text=Engine.Get(result,"text").Trim(),Confidence=n==0?0:0.65f*(sum/n)+0.35f*min};
    }
    internal const int Rate=16000;
    internal static Utterance Recognize(IEnumerable<byte[]> audio,Func<bool> finish,Action<string,int> update,CancellationToken ct,bool conversation=false){
        if(!Ready)throw new InvalidOperationException("Offline speech is not ready.");
        IntPtr r=vosk_recognizer_new(model,Rate);
        if(r==IntPtr.Zero)throw new InvalidOperationException("Couldn’t create an English recognizer.");
        try{
            vosk_recognizer_set_words(r,1);
            // Give the acoustic model a quiet lead-in when the first word
            // begins immediately after the microphone opens.
            var lead=new byte[Rate/2];
            vosk_recognizer_accept_waveform(r,lead,lead.Length);
            int total=0,quiet=0,stable=0,peak=0;bool started=false;string partial="";
            foreach(var block in audio){
                ct.ThrowIfCancellationRequested();
                if(block.Length==0)continue;
                total+=block.Length;
                int state=vosk_recognizer_accept_waveform(r,block,block.Length);
                if(state<0)throw new IOException("Unable to decode microphone data.");
                if(state==1){
                    var result=Final(vosk_recognizer_result(r));
                    if(result.Text!="")return result;
                }
                string next=Engine.Get(Decode(vosk_recognizer_partial_result(r)),"partial");
                bool unchanged=next.Length>0&&next==partial;
                stable=unchanged?stable+block.Length:0;
                if(next!=""){started=true;partial=next;}
                int level=Dictation.Level(block);
                peak=Math.Max(peak,level);
                quiet=level<=Math.Min(18,peak/4)?quiet+block.Length:0;
                update(partial,level);
                if(finish()||!started&&total>=Rate*2*10)break;
                if(total>=Rate*2*45){
                    var longText=Final(vosk_recognizer_final_result(r));
                    longText.Confidence=0;return longText;
                }
                // A stable phrase and 480 ms of quiet can end a Chat turn early.
                // Moving hypotheses, noisy rooms and all action goals use the decoder's endpoint.
                if(conversation&&peak>=32&&started&&quiet>=Rate*2*480/1000&&stable>=Rate*2*160/1000)break;
            }
            ct.ThrowIfCancellationRequested();
            var last=Final(vosk_recognizer_final_result(r));
            if(finish())last.Confidence=0;
            return last;
        }finally{vosk_recognizer_free(r);}
    }
}
}
