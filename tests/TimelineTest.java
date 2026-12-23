package app.mochimo;
public final class TimelineTest{
 public static void main(String[] args){
 Timeline t=new Timeline();t.cut=true;t.stretch=2;
 t.record(100000,true);t.record(120000,true);t.record(150000,false);
 t.record(200000,true);t.record(240000,false);
 assert t.convert(50,true)==100;
 assert t.convert(120,true)==200;
 assert t.convert(200,false)==150;
 assert t.convert(220,true)==300;
 assert t.convert(320,false)==250;
 assert t.convert(300,true)==420;
 t.offset=1000000;
 assert t.convert(1320,true)==460;
 assert t.convert(460,false)==1320;
 System.out.println("Timeline checks passed");
 }}
