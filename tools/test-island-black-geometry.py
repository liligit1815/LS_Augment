"""Check layout separation across widths/fonts/densities and fixed-palette contrast."""
from pathlib import Path
import os, subprocess, tempfile
ROOT=Path(__file__).resolve().parents[1]
SRC=ROOT/'android/app/src/main/java/ls/augment/com'
JAVA=r'''
import ls.augment.com.*;
public class TestBlackGeometry{
 static int checks;static void check(boolean b,String s){checks++;if(!b)throw new AssertionError(s);}
 static double channel(int x){double v=x/255.;return v<=.04045?v/12.92:Math.pow((v+.055)/1.055,2.4);}
 static double luminance(int c){return .2126*channel((c>>16)&255)+.7152*channel((c>>8)&255)+.0722*channel(c&255);}
 public static void main(String[]args){
  for(float d:new float[]{1f,1.5f,2.75f,3.25f,4f})for(float font:new float[]{1f,1.3f,1.5f,2f,3f})for(int outer:new int[]{240,280,320,336,360,412}){
   int width=Math.round((outer-32)*d),header=Math.round((28*font+6)*d),time=Math.round((14*font+8)*d),action=Math.round(48*d);
   var g=new IslandMediaGeometry(width,header,time,d);
   check(g.headerHeight>=header,"large text fits header");check(g.seekTop>=g.headerHeight+Math.round(12*d),"progress below header");
   check(g.seekHeight>=time,"time labels fit");check(g.controlsTop>=g.seekTop+g.seekHeight+Math.round(8*d),"controls below progress");
   check(g.controlsWidth>=action*3,"three transport touch targets fit");
   check(g.separateAux?g.auxTop>=g.controlsTop+action:g.controlsWidth+action*2<=width,"favorite and cast do not overlap transport");
   check(g.height>=g.auxTop+action+Math.round(32*d),"panel includes bottom inset");
  }
  check(IslandVisualSpec.background(false)==0xff000000&&IslandVisualSpec.background(true)==0xff000000,"opaque in both themes");
  for(int c:new int[]{IslandVisualSpec.PRIMARY,IslandVisualSpec.SECONDARY,IslandVisualSpec.MUSIC,IslandVisualSpec.INFORMATION,IslandVisualSpec.TIMER,IslandVisualSpec.RECORDING,IslandVisualSpec.POSITIVE})
   check((luminance(c)+.05)/.05>=4.5,"text and accents meet 4.5:1 against black");
  check((luminance(IslandVisualSpec.PRIMARY)+.05)/(luminance(IslandVisualSpec.CONTROL)+.05)>=4.5,"button text readable");
  System.out.println("PASS black media geometry and contrast: "+checks+" checks (150 width/font/density cases)");
 }
}'''
java=Path(os.environ.get('JAVA_HOME','C:/Program Files/Android/openjdk/jdk-21.0.8'))/'bin'
with tempfile.TemporaryDirectory(prefix='duo-black-geometry-') as directory:
    p=Path(directory);(p/'TestBlackGeometry.java').write_text(JAVA,'utf-8')
    subprocess.run([str(java/'javac'),'-encoding','UTF-8','-d',directory,str(p/'TestBlackGeometry.java'),str(SRC/'IslandVisualSpec.java'),str(SRC/'IslandMediaGeometry.java')],check=True)
    subprocess.run([str(java/'java'),'-cp',directory,'TestBlackGeometry'],check=True)
