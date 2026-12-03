package huaning.stone;
import java.util.*;
public final class StoneRegistryTest {
 public static void main(String[] a) throws Exception {
  var r = new StoneRegistry(); var owner = UUID.randomUUID(); var visitor = UUID.randomUUID();
  var s = r.register(owner, "花柠小镇", new StoneRegistry.Location("minecraft:overworld",0,64,0));
  check(r.mayTravelTo(owner,s.id())); check(!r.mayTravelTo(visitor,s.id()));
  try { r.setShared(visitor,s.id(),true); throw new AssertionError("visitor changed sharing"); } catch(SecurityException expected) {}
  r.setShared(owner,s.id(),true); check(r.mayTravelTo(visitor,s.id())); check(r.publicStones().size()==1);
  r.setShared(owner,s.id(),false); check(!r.mayTravelTo(visitor,s.id()));
  r.activate(visitor,s.id()); check(r.mayTravelTo(visitor,s.id())); r.remove(owner,s.id());
  check(!r.mayTravelTo(visitor,s.id())); check(r.personal(visitor).isEmpty());
  var loc = new StoneRegistry.Location("minecraft:the_nether", 5, 70, -12);
  var stone2 = r.register(owner, "地狱门", loc);
  check(r.find(stone2.id()).orElseThrow().equals(stone2));
  check(r.at(loc).orElseThrow().equals(stone2));
  r.activate(visitor, stone2.id());
  r.setShared(owner, stone2.id(), true);
  r.removeFromPublic(stone2.id());
  check(!r.find(stone2.id()).orElseThrow().shared());
  check(r.mayTravelTo(visitor, stone2.id()));
  check(r.removeAt(loc));
  check(r.find(stone2.id()).isEmpty() && r.at(loc).isEmpty());
  check(!r.mayTravelTo(visitor, stone2.id()) && r.personal(visitor).isEmpty());
  check(!r.removeAt(loc));
  var file = java.nio.file.Files.createTempDirectory("flower-book").resolve("player.json");
  var book = TravelBook.load(file);
  var date = java.time.LocalDate.of(2026, 11, 19);
  check(TravelBook.stamp(book, stone2, date));
  TravelBook.save(file, book);
  var restored = TravelBook.load(file);
  check(!TravelBook.stamp(restored, stone2, date.plusDays(1)));
  check(restored.getAsJsonObject("visits").getAsJsonObject(stone2.id().toString()).get("date").getAsString().equals(date.toString()));
  check(TravelBook.load(file.resolveSibling("other.json")).getAsJsonObject("visits").size()==0);
  var partialFile = java.nio.file.Files.createTempDirectory("flower-book-partial").resolve("partial.json");
  java.nio.file.Files.writeString(partialFile, "{}");
  var partial = TravelBook.load(partialFile);
  check(partial.has("favorites") && partial.has("visits") && partial.has("recent"));
  var s3 = r.register(owner, "  星光镇  ", new StoneRegistry.Location("minecraft:overworld", 10, 64, 10));
  check(s3.name().equals("星光镇"));
  check(r.countOwned(owner) == 1 && r.countOwned(visitor) == 0);
  r.rename(owner, s3.id(), "  新星光镇  ");
  check(r.find(s3.id()).orElseThrow().name().equals("新星光镇"));
  try { r.rename(owner, s3.id(), "§c非法名"); throw new AssertionError("accepted section sign"); } catch (IllegalArgumentException expected) {}
  try { r.register(owner, "bad\nname", new StoneRegistry.Location("minecraft:overworld", 11, 64, 11)); throw new AssertionError("accepted control char"); } catch (IllegalArgumentException expected) {}
  var cfgFile = java.nio.file.Files.createTempDirectory("flower-cfg").resolve("flowerstone.json");
  var cfgDefault = FlowerConfig.load(cfgFile);
  check(cfgDefault.teleportCooldownSeconds == 2 && cfgDefault.allowCrossDimension && cfgDefault.protectStonesFromNonOwners);
  cfgDefault.teleportCooldownSeconds = 10;
  cfgDefault.allowCrossDimension = false;
  cfgDefault.maxStonesPerPlayer = 5;
  cfgDefault.teleportExpCost = 25;
  FlowerConfig.save(cfgFile, cfgDefault);
  var cfgReloaded = FlowerConfig.load(cfgFile);
  check(cfgReloaded.teleportCooldownSeconds == 10 && !cfgReloaded.allowCrossDimension && cfgReloaded.maxStonesPerPlayer == 5 && cfgReloaded.teleportExpCost == 25);
  java.nio.file.Files.writeString(cfgFile, "{\"teleportCooldownSeconds\": 9999, \"maxStonesPerPlayer\": -5}");
  var cfgClamped = FlowerConfig.load(cfgFile);
  check(cfgClamped.teleportCooldownSeconds == 300 && cfgClamped.maxStonesPerPlayer == 0);
  System.out.println("StoneRegistry permission, location and deletion checks passed");
 }
 private static void check(boolean ok) { if(!ok) throw new AssertionError(); }
}
