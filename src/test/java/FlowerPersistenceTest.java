import huaning.stone.StoneRegistry;
import java.nio.file.*;
import java.util.*;
public class FlowerPersistenceTest {
 public static void main(String[] a) throws Exception {
  Path dir=Files.createTempDirectory("stone-test"), f=dir.resolve("data.dat");
  var r=new StoneRegistry(); var owner=UUID.randomUUID();var visitor=UUID.randomUUID();
  var stone=r.register(owner,"花柠小镇",new StoneRegistry.Location("minecraft:overworld",123,64,-4));
  r.activate(visitor,stone.id());r.setShared(owner,stone.id(),true);r.save(f);
  var loaded=StoneRegistry.load(f);
  if(!loaded.mayTravelTo(owner,stone.id()) || !loaded.mayTravelTo(visitor,stone.id()) || !loaded.publicStones().get(0).name().equals("花柠小镇"))throw new AssertionError();
  loaded.setShared(owner,stone.id(),false);loaded.remove(owner,stone.id());loaded.save(f);
  if(StoneRegistry.load(f).mayTravelTo(visitor,stone.id()))throw new AssertionError();
  Files.write(f,new byte[]{1,2,3});try{StoneRegistry.load(f);throw new AssertionError();}catch(java.io.IOException expected){}
  System.out.println("Persistence round-trip, delete and corrupt-data checks passed");
 }
}
