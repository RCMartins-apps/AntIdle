package pt.rcmartins.antidle.game

import munit.FunSuite
import pt.rcmartins.antidle.model._
import pt.rcmartins.antidle.game.saves.AllDataForSave
import zio.json._

class EventLogSuite extends FunSuite {
  test("routine floods preserve explicit loss and research events even after copy changes") {
    val start = AllData.initial
      .addEvent(EventLog.important("Brood Care unlocked."))
      .addEvent(EventLog.loss("A worker failed to return."))
    val flooded = (1 to 100).foldLeft(start) { (data, count) =>
      data.addEvent(EventLog.returned(s"Hauled $count from Meadow.", "meadow", "sugar", "haul"))
    }
    assert(flooded.messages.contains("Brood Care unlocked."))
    assert(flooded.messages.contains("A worker failed to return."))
    val entries =
      EventLog.timeline(flooded.events).filter(_.events.head.category == EventLog.Category.Routine)
    assertEquals(entries.size, 1)
    assertEquals(entries.head.events.size, 30)
    assertEquals(entries.head.events.head.text, "Hauled 100 from Meadow.")
    val loaded =
      AllDataForSave.fromAllData(flooded).toJson.fromJson[AllDataForSave].toOption.get.toAllData
    assertEquals(loaded.events, flooded.events)
  }

  test("routine reports group independently by source, resource, and activity") {
    val events = Seq(
      EventLog.returned("1", "meadow", "sugar", "haul"),
      EventLog.returned("2", "meadow", "protein", "haul"),
      EventLog.returned("3", "cache", "protein", "haul"),
      EventLog.returned("4", "cache", "protein", "retrieval"),
      EventLog.returned("5", "meadow", "sugar", "haul")
    )
    val groups = EventLog.timeline(events)
    assertEquals(groups.map(_.events.size), Seq(2, 1, 1, 1))
    assertEquals(groups.map(_.events.head.text), Seq("1", "2", "3", "4"))
  }

  test("timeline keeps repeated notices and places reports at their newest occurrence") {
    val notice = EventLog.legacy("Ready")
    val haul = EventLog.returned("New haul", "a", "sugar", "haul")
    val older = haul.copy(text = "Old haul")
    val rows = EventLog.timeline(Seq(notice, haul, notice, older))
    assertEquals(rows.map(_.events), Seq(Seq(notice), Seq(haul, older), Seq(notice)))
    assertEquals(rows.map(_.key).distinct.size, 3)
  }

  test("events use simulated colony time and grouped reports keep the newest time") {
    val initial = AllData.initial
    val advanced = initial.copy(world =
      initial.world.copy(
        currentTick = 100L,
        targetTick = 900L,
        colonyStartTick = Some(50L)
      )
    )
    val older = advanced.addEvent(EventLog.returned("Old haul", "meadow", "sugar", "haul"))
    val newer = older
      .copy(world = older.world.copy(currentTick = 110L))
      .addEvent(EventLog.returned("New haul", "meadow", "sugar", "haul"))
      .addEvent(EventLog.important("New research"))
    val loaded =
      AllDataForSave.fromAllData(newer).toJson.fromJson[AllDataForSave].toOption.get.toAllData
    assertEquals(loaded.events.map(_.colonyTick), Seq(Some(60L), Some(60L), Some(50L)))
    assertEquals(EventLog.timeline(loaded.events).last.events.head.colonyTick, Some(60L))
    assertEquals(EventLog.colonyTime(60L), "12s")
  }

  test("a string-only legacy save retains text and inferred importance") {
    val text = Seq("Meadow: collected 10 sugar.", "Aging: 3 workers lost.", "Legacy message")
    val saved = AllDataForSave.fromAllData(AllData.initial).copy(messages = text, events = None)
    val loaded = saved.toJson.fromJson[AllDataForSave].toOption.get.toAllData
    assertEquals(loaded.messages, text)
    assert(loaded.events.forall(_.colonyTick.isEmpty))
    assertEquals(loaded.events.map(_.category.cssName), Seq("routine", "loss", "notice"))
  }

}
