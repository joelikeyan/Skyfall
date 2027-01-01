using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Runtime.InteropServices;
using System.Threading;
namespace Skyfall {
// Event-driven default input, 16 kHz 16-bit mono PCM. No audio is written to disk.
// https://learn.microsoft.com/windows/win32/api/mmeapi/nf-mmeapi-waveinopen
static class Dictation {
    [StructLayout(LayoutKind.Sequential, Pack=2)]
    struct Format {
        public ushort tag,channels;
        public uint rate,bytes;
        public ushort align,bits,extra;
    }
    [StructLayout(LayoutKind.Sequential)]
    struct Header {
        public IntPtr data;
        public uint length,recorded;
        public UIntPtr user;
        public uint flags,loops;
        public IntPtr next,reserved;
    }
    const string Device="winmm.dll";
    [DllImport(Device)]static extern uint waveInOpen(out IntPtr handle,uint id,ref Format format,IntPtr signal,IntPtr user,uint flags);
    [DllImport(Device)]static extern uint waveInPrepareHeader(IntPtr handle,IntPtr header,int size);
    [DllImport(Device)]static extern uint waveInUnprepareHeader(IntPtr handle,IntPtr header,int size);
    [DllImport(Device)]static extern uint waveInAddBuffer(IntPtr handle,IntPtr header,int size);
    [DllImport(Device)]static extern uint waveInStart(IntPtr handle);
    [DllImport(Device)]static extern uint waveInReset(IntPtr handle);
    [DllImport(Device)]static extern uint waveInClose(IntPtr handle);
    static readonly int headerSize=Marshal.SizeOf(typeof(Header));
    internal const int Chunk=2560; // 80 ms
    static void Check(uint code){
        if(code!=0)throw new InvalidOperationException("Windows microphone error "+code+". Check the default input or switch to Windows dictation.");
    }
    internal static int Level(byte[] pcm){
        int peak=0;
        for(int i=0;i<pcm.Length-1;i+=2){
            int sample=(short)(pcm[i]|pcm[i+1]<<8);
            peak=Math.Max(peak,Math.Abs(sample));
        }
        if(peak==0)return 0;
        return Math.Min(100,Math.Max(1,(int)Math.Round(100+20*Math.Log10(peak/32768.0)*1.5)));
    }
    internal static int Measure(CancellationToken ct){
        int total=0,peak=0;
        foreach(byte[] pcm in Microphone(ct)){
            total+=pcm.Length;peak=Math.Max(peak,Level(pcm));Array.Clear(pcm,0,pcm.Length);
            if(total>=64000)break;
        }
        if(total<64000)throw new IOException("The Windows input stream ended early.");
        return peak;
    }
    internal static IEnumerable<byte[]> Microphone(CancellationToken ct){
        var format=new Format{tag=1,channels=1,rate=16000,bytes=32000,align=2,bits=16};
        using(var ready=new AutoResetEvent(false)){
            var queue=new IntPtr[24];int prepared=0;
            ct.ThrowIfCancellationRequested();
            IntPtr input;
            Check(waveInOpen(out input,0xffffffff,ref format,ready.SafeWaitHandle.DangerousGetHandle(),IntPtr.Zero,0x50000));
            try{
                for(int i=0;i<queue.Length;i++){
                    IntPtr ptr=queue[i]=Marshal.AllocHGlobal(headerSize+Chunk);
                    var hdr=new Header{data=IntPtr.Add(ptr,headerSize),length=Chunk};
                    Marshal.StructureToPtr(hdr,ptr,false);
                    Check(waveInPrepareHeader(input,ptr,headerSize));prepared++;
                    Check(waveInAddBuffer(input,ptr,headerSize));
                }
                ct.ThrowIfCancellationRequested();
                Check(waveInStart(input));
                var signals=new[]{ready,ct.WaitHandle};int index=0;
                var timeout=Stopwatch.StartNew();
                for(;;){
                    ct.ThrowIfCancellationRequested();
                    var p=queue[index];var h=(Header)Marshal.PtrToStructure(p,typeof(Header));
                    if((h.flags&1)==0){
                        if(timeout.ElapsedMilliseconds>4000)throw new TimeoutException("The microphone did not deliver audio.");
                        WaitHandle.WaitAny(signals,200);continue;
                    }
                    if(h.recorded>Chunk||h.recorded%2!=0)throw new InvalidOperationException("Invalid microphone format.");
                    byte[] samples=new byte[h.recorded];
                    Marshal.Copy(IntPtr.Add(p,headerSize),samples,0,samples.Length);
                    Check(waveInAddBuffer(input,p,headerSize));
                    index=(index+1)%queue.Length;timeout.Restart();
                    yield return samples;
                }
            }finally{
                waveInReset(input);
                for(int i=0;i<queue.Length;i++){
                    if(queue[i]==IntPtr.Zero)continue;
                    // Never release a buffer that a device driver still owns.
                    if(i>=prepared||waveInUnprepareHeader(input,queue[i],headerSize)==0)Marshal.FreeHGlobal(queue[i]);
                }
                waveInClose(input);
            }
        }
    }
}
}
