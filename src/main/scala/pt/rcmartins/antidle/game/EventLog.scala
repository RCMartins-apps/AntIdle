package pt.rcmartins.antidle.game

import zio.json._

/** Categories and groups are assigned at the source. Text inference is for legacy saves. */
object EventLog {
  case class Entry(text: String, reports: Int, kind: String, colonyTick: Option[Long])
  sealed abstract class Category(val cssName: String)
  object Category {
    case object Loss extends Category("loss")
    case object Important extends Category("important")
    case object Routine extends Category("routine")
    case object Notice extends Category("notice")
    implicit val codec: JsonCodec[Category] = DeriveJsonCodec.gen[Category]
  }

  case class Group(source: String, resource: String, activity: String)
  object Group {
    implicit val codec: JsonCodec[Group] = DeriveJsonCodec.gen[Group]
  }

  case class Event(
      text: String,
      category: Category,
      group: Option[Group] = None,
      colonyTick: Option[Long] = None
  )

  object Event {
    implicit val codec: JsonCodec[Event] = DeriveJsonCodec.gen[Event]
  }

  import Category._

  def loss(text: String): Event = Event(text, Loss)
  def important(text: String): Event = Event(text, Important)
  def returned(text: String, source: String, resource: String, activity: String): Event =
    Event(text, Routine, Some(Group(source, resource, activity)))

  def legacy(text: String): Event = {
    val category = legacyCategory(text)
    if (category != Routine) Event(text, category)
    else {
      val source = text.takeWhile(_ != ':')
      if (text.contains(": collected "))
        returned(text, source, text.split(' ').lastOption.getOrElse("").stripSuffix("."), "haul")
      else if (text.endsWith(" knowledge.")) returned(text, source, "knowledge", "search")
      else returned(text, source, "protein", "carcass")
    }
  }

  private def legacyCategory(text: String): Category = {
    val lower = text.toLowerCase
    if (
      lower.startsWith("aging:") || lower.contains("starvation") || lower.contains(
        "casualties"
      ) || lower.contains("combat losses") || lower.contains("abandoned")
    ) Loss
    else if (
      lower.startsWith("discovery:") || lower.startsWith("scouts revealed") || lower.startsWith(
        "research completed:"
      ) || lower.contains("queen has matured") || lower.contains("outpost established") || lower
        .contains("outpost expanded")
    ) Important
    else if (
      lower.contains(": collected ") || lower
        .endsWith(" knowledge.") || lower.startsWith("carcass returned:")
    ) Routine
    else Notice
  }

  def append(events: Seq[Event], event: Event): Seq[Event] = {
    var significant = 0
    var routine = 0
    var notices = 0
    (event +: events).filter { entry =>
      entry.category match {
        case Loss | Important => significant += 1; significant <= 20
        case Routine          => routine += 1; routine <= 30
        case Notice           => notices += 1; notices <= 10
      }
    }
  }

  def colonyTime(tick: Long): String = {
    val seconds = tick / Constants.TicksPerSecond
    val minutes = seconds / 60
    if (minutes >= 60) s"${minutes / 60}h ${minutes % 60}m"
    else if (minutes > 0) s"${minutes}m ${seconds % 60}s"
    else s"${seconds}s"
  }

  def routine(events: Seq[Event]): Seq[Entry] = {
    val reports = events.filter(_.category == Routine)
    val groups = reports.groupBy(event => event.group.toRight(event.text))
    reports.map(event => event.group.toRight(event.text)).distinct.map { key =>
      val group = groups(key)
      Entry(group.head.text, group.size, Routine.cssName, group.head.colonyTick)
    }
  }

}
