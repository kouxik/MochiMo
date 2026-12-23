package app.mochimo;

import java.util.ArrayList;

// One record per run, even on a long still. Source times are microseconds.
final class Timeline {
    static final class Run {
        final long from,prior;
        long to;
        Run(long start,long previous){from=start;prior=previous;}
    }
    final ArrayList<Run> runs=new ArrayList<>();
    private Run open;
    private long removed;
    int stretch=1, fps=30, sourceFps=30, frames;
    boolean cut;
    long offset;
    void record(long t,boolean duplicate){
        if(duplicate && open==null){
            open=new Run(t,removed);
            runs.add(open);
        }else if(!duplicate && open!=null){
            open.to=t;removed+=t-open.from;open=null;
        }
    }
    int convert(int ms,boolean toOutput){
        long time=toOutput?Math.max(0,ms*1000L-offset):ms*1000L/stretch;
        if(cut){
            int lo=0,hi=runs.size();
            while(lo<hi){
                int mid=(lo+hi)>>>1;
                Run r=runs.get(mid);
                if(time>=r.from-(toOutput?0:r.prior))lo=mid+1;
                else hi=mid;
            }
            if(lo>0){
                Run r=runs.get(lo-1);
                time=toOutput?Math.max(r.from,time-(r.to-r.from))-r.prior:time+r.prior+r.to-r.from;
            }
        }
        return (int)(((toOutput?time*stretch:time+offset)+500)/1000);
    }
}
