using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Diagnostics;
using System.Speech.AudioFormat;
using System.Speech.Synthesis;
using System.Threading;
using System.Reflection;

namespace Skyfall {
// In-memory speech and synthetic app frames only. No device input, audio output or customer content.
static class PerformanceTests {
    static readonly string report=Assembly.GetExecutingAssembly().GetName().Name+"-performance.txt";
    static void Log(string line){File.AppendAllText(report,line+Environment.NewLine);}
    sealed class AudioProbe:MemoryStream {
        internal readonly Stopwatch Time=new Stopwatch();
        internal long First=-1;
        public override void Write(byte[] data,int start,int size){
            if(First<0){
                for(int i=start;i<start+size-1;i+=2){
                    int sample=(short)(data[i]|(data[i+1]<<8));
                    if(Math.Abs(sample)>64){Interlocked.CompareExchange(ref First,Time.ElapsedMilliseconds,-1);break;}
                }
            }
            base.Write(data,start,size);
        }
    }
    static void Chat(string goal,int trial){
        using(var probe=new AudioProbe())
        using(var tts=new SpeechSynthesizer())
        using(var done=new ManualResetEvent(false)){
            tts.SetOutputToAudioStream(probe,new SpeechAudioFormatInfo(16000,AudioBitsPerSample.Sixteen,AudioChannel.Mono));
            // Keep this test about synthesis, with no sound routed to a speaker.
            long firstText=-1,firstPhrase=-1;
            int count=0,completed=0;
            tts.SpeakCompleted+=(o,e)=>{Interlocked.Increment(ref completed);done.Set();};
            Action<string> speak=part=>{
                if(firstPhrase<0)firstPhrase=probe.Time.ElapsedMilliseconds;
                count++;tts.SpeakAsync(part);
            };
            var flow=new SpeechFlow(speak);
            var sw=probe.Time;
            sw.Start();
            var answer=Engine.Ask(App.instructions,new List<Turn>(),goal,null,null,s=>{
                if(firstText<0)firstText=sw.ElapsedMilliseconds;
                flow.Push(s);
            },CancellationToken.None).GetAwaiter().GetResult();
            long whole=sw.ElapsedMilliseconds;
            flow.Push(answer,true);
            while(Volatile.Read(ref completed)<count){
                if(!done.WaitOne(10000))throw new Exception("Speech did not complete.");
                done.Reset();
            }
            if(probe.First<0||firstText<0||count==0)throw new Exception("No speech or reply.");
            Log("voice "+trial+" firstText="+firstText+" firstPhrase="+firstPhrase+" firstPCM="+probe.First+
                " fullText="+whole+" chars="+answer.Length+" segments="+count);
        }
    }
    static void Navigation(int trial){
        const string goal="Go forward one page and tell me the new heading and number. Leave the Notes field alone.";
        var history=new List<Turn>();
        var fast=new FastPlan();var moves=new List<string>();
        var apps=new List<Target>{new Target{App="Paint"},new Target{App="Notepad",Launch="test"}};
        var before=Tests.Card(0);before.Active=true;
        var after=Tests.Card(1);after.Active=true;
        var sw=Stopwatch.StartNew();
        var next=fast.Next(before,goal,moves,apps,history,CancellationToken.None,null).GetAwaiter().GetResult();
        long first=sw.ElapsedMilliseconds;
        if(next.Kind!="click"||next.Control==null||next.Control.Name!="Next")throw new Exception("Bad first action "+next.Kind+" "+next.Reason);
        moves.Add(next.Description());
        var stop=fast.Next(after,goal,moves,apps,history,CancellationToken.None,null).GetAwaiter().GetResult();
        Log("page "+trial+" firstStep="+first+" completion="+sw.ElapsedMilliseconds+" answer="+stop.Reason);
        if(stop.Kind!="done"||!stop.Reason.Contains("26")||stop.Reason.IndexOf("OCEAN",StringComparison.OrdinalIgnoreCase)<0)
            throw new Exception("Navigation failed to stop with the correct result.");
    }
    static void Dictation(){
        if(!LocalSpeech.Included)return;
        var prep=Stopwatch.StartNew();LocalSpeech.Prepare(CancellationToken.None);
        Log("recognizer ready="+prep.ElapsedMilliseconds);
        foreach(string words in new[]{"What is two plus two?","What comes after that number?","Tell me about the weather.","What do you see on the screen?","Write a short story."}){
            var blocks=LiveChecks.SyntheticPcm(words).ToArray();
            int used=0;
            int last=Array.FindLastIndex(blocks,b=>DictationLevel(b)>0)+1;
            var got=LocalSpeech.Recognize(blocks.Select(b=>{used++;return b;}),()=>false,(s,l)=>{},CancellationToken.None,true);
            Log("dictation quiet="+((used-last)*Skyfall.Dictation.Chunk*500/LocalSpeech.Rate)+" heard="+got.Text+" confidence="+got.Confidence.ToString("0.00"));
        }
    }
    static int DictationLevel(byte[] block){return Skyfall.Dictation.Level(block);}
    public static int Run(){
        File.WriteAllText(report,"Synthetic warm-model tests in ms. "+Engine.Default+Environment.NewLine);
        try{
            Engine.Model=Engine.Default;Engine.Preload(Engine.Model);
            Dictation();
            for(int i=1;i<=5;i++){
                Chat("Tell me four short sentences about a clear night sky. Begin with one sentence about stars.",i);
                Navigation(i);
            }
            for(int i=6;i<=8;i++)Chat("What is two plus two? Give just the number.",i);
            Log("PASS");return 0;
        }catch(Exception e){Log(e.ToString());return 1;}
    }
}
}
