from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory

# Exercise the real governor with a deterministic server clock and a single in-memory world.
workspace = TemporaryDirectory()
p = Path(workspace.name)
s = (Path(__file__).resolve().parents[1] / 'ikaris-server/src/main/java/com/ikaris/core/concurrent/IkarisAdaptiveScaler.java').read_text(encoding='utf-8')
s='\n'.join(line for line in s.splitlines() if not line.startswith(('package ','import com','import org')))
(p/'IkarisAdaptiveScaler.java').write_text(s+'''
enum SpawnCategory { MONSTER, ANIMAL, WATER_ANIMAL, WATER_AMBIENT, WATER_UNDERGROUND_CREATURE, AXOLOTL, AMBIENT }
class World {
 UUID id=UUID.randomUUID(); int cap=100, sim=8,view=10;
 UUID getUID(){return id;} int getSimulationDistance(){return sim;} int getViewDistance(){return view;}
 void setViewDistance(int x){view=x;} void setSimulationDistance(int x){sim=x;}
 int getSpawnLimit(SpawnCategory t){return t==SpawnCategory.MONSTER?cap:0;}
 void setSpawnLimit(SpawnCategory t,int x){assert t==SpawnCategory.MONSTER;cap=x;}
}
class Bukkit {
 static World w=new World(); static double mspt;
 static java.util.List<World> getWorlds(){return java.util.List.of(w);}
 static java.util.List<String> getOnlinePlayers(){return java.util.List.of("active");}
 static double getAverageTickTime(){return mspt;} static double[] getTPS(){return new double[]{20};}
}
class IkarisConfig {
 static boolean enabled=true,caps=true;
 static boolean adaptiveDistanceEnabled(){return enabled;} static boolean adaptiveScaleMobCaps(){return caps;}
 static int adaptiveDegradeMspt(){return 40;} static int adaptiveViewDegradeMspt(){return 47;}
 static int adaptiveRecoverMspt(){return 30;} static int minSimulationDistance(){return 4;}
 static int maxSimulationDistance(){return 8;} static int minViewDistance(){return 6;}
 static int maxViewDistance(){return 10;} static int adaptiveMobCapFloorPercent(){return 60;}
}
class Check {
 static void window(int ms){Bukkit.mspt=ms; for(int i=0;i<100;i++)IkarisAdaptiveScaler.tick();}
 public static void main(String[] args){
 World w=Bukkit.w;window(60);assert w.cap==100;window(60);assert w.cap==80;window(60);assert w.cap==60;
 window(42);assert w.cap==100;window(60);assert w.cap==80;
 IkarisConfig.caps=false;window(36);assert w.cap==100;
 IkarisConfig.caps=true;window(60);assert w.cap==60;w.cap=73;IkarisConfig.enabled=false;window(30);assert w.cap==73;
 IkarisConfig.enabled=true;for(int i=0;i<30;i++)window(20);assert w.sim==8 && w.view==10;
 window(60);window(60);IkarisAdaptiveScaler.shutdown();assert w.cap==73;
 System.out.println("Governor recovery passed");
 }
}
''')
subprocess.run(['javac','IkarisAdaptiveScaler.java'],cwd=p,check=True)
subprocess.run(['java','-ea','Check'],cwd=p,check=True)
