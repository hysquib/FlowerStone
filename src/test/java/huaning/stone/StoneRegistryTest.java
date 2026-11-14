package huaning.stone;
import java.util.*;
public final class StoneRegistryTest {
 public static void main(String[] a) {
  var r = new StoneRegistry(); var owner = UUID.randomUUID(); var visitor = UUID.randomUUID();
  var s = r.register(owner, "花柠小镇", new StoneRegistry.Location("minecraft:overworld",0,64,0));
  check(r.mayTravelTo(owner,s.id())); check(!r.mayTravelTo(visitor,s.id()));
  try { r.setShared(visitor,s.id(),true); throw new AssertionError("visitor changed sharing"); } catch(SecurityException expected) {}
  r.setShared(owner,s.id(),true); check(r.mayTravelTo(visitor,s.id())); check(r.publicStones().size()==1);
  r.setShared(owner,s.id(),false); check(!r.mayTravelTo(visitor,s.id()));
  r.activate(visitor,s.id()); check(r.mayTravelTo(visitor,s.id())); r.remove(owner,s.id());
  check(!r.mayTravelTo(visitor,s.id())); check(r.personal(visitor).isEmpty());
  System.out.println("StoneRegistry: 8 checks passed");
 }
 private static void check(boolean ok) { if(!ok) throw new AssertionError(); }
}
