using System;
using System.Text.RegularExpressions;

namespace Skyfall {
// Ollama yields cumulative text. Keep one cursor per response so a repeated final
// callback, a mid-word chunk or a late dispatcher update can't replay old speech.
sealed class SpeechFlow {
    readonly Action<string> play;
    int sent;
    bool finished;
    static readonly Regex Short=new Regex(@"(?:^|\s)(?:[A-Za-z]|Mrs?|Ms|Dr|Prof|St|Sr|Jr|vs|etc|e\.g|i\.e)\.$",RegexOptions.IgnoreCase);
    static readonly Regex Links=new Regex(@"\[([^\]\r\n]+)\]\([^\)\r\n]*\)");
    internal SpeechFlow(Action<string> play){this.play=play;}
    internal void Cancel(){finished=true;}
    internal void Push(string cumulative,bool final=false){
        if(finished||string.IsNullOrEmpty(cumulative))return;
        string s=cumulative.TrimStart();
        if(sent>s.Length)return;
        int start=sent;
        for(int i=start;i<s.Length&&!finished;i++){
            // Treat Markdown code as one silent span even across callbacks.
            if(s[i]=='\u0060'){
                int n=1;
                while(i+n<s.Length&&s[i+n]=='\u0060')n++;
                if(i+n==s.Length&&!final)break;
                int end=s.IndexOf(new string('\u0060',n),i+n,StringComparison.Ordinal);
                if(end<0){
                    if(final&&n>=3){Emit(s,start,i);if(!finished)play("Code is shown in the reply.");sent=s.Length;}
                    break;
                }
                if(n>=3){
                    Emit(s,start,i);
                    if(!finished)play("Code is shown in the reply.");
                    sent=start=end+n;
                }
                i=end+n-1;continue;
            }
            bool line=s[i]=='\n';
            bool stop=s[i]=='.'||s[i]=='!'||s[i]=='?';
            bool pause=i-start>=32&&(s[i]==','||s[i]==';'||s[i]==':'||s[i]=='—');
            // On long unpunctuated answers give the voice a head start at a whole word.
            bool longPhrase=i-start>=(start==0?78:145)&&char.IsWhiteSpace(s[i]);
            if(!line&&!stop&&!pause&&!longPhrase)continue;
            int edge=i+1;
            if(stop||pause){
                while(edge<s.Length&&"\"’”')]*".IndexOf(s[edge])>=0)edge++;
                if(edge==s.Length&&!final||edge<s.Length&&!char.IsWhiteSpace(s[edge]))continue;
                int from=Math.Max(start,i-12);
                if(s[i]=='.'&&Short.IsMatch(s.Substring(from,i-from+1)))continue;
                if(s[i]=='.'&&i-start<=4&&Regex.IsMatch(s.Substring(start,i-start),@"^\s*\d{1,2}$"))continue;
            }
            Emit(s,start,edge);
            sent=start=edge;i=edge-1;
        }
        if(final&&!finished){
            if(sent<s.Length)Emit(s,sent,s.Length);
            finished=true;
        }
    }
    void Emit(string s,int start,int end){
        if(end<=start||finished)return;
        string part=s.Substring(start,end-start);
        part=Links.Replace(part,"$1").Replace("**","").Replace("\u0060","").Trim();
        part=Regex.Replace(part,@"^(?:#{1,6}|[-*])\s+","");
        if(part.Length>0)play(part);
    }
}
}
