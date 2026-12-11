package pt.rcmartins.antidle.model

import zio.json._
import pt.rcmartins.antidle.game.balance.PopulationBalance

sealed trait AntBrood {

  def initialTick: Long
  def name: String

  def isEgg: Boolean
  def isLarvae: Boolean
  def isPupae: Boolean

}

object AntBrood {

  implicit val decoder: JsonDecoder[AntBrood] = DeriveJsonDecoder.gen[AntBrood]
  implicit val encoder: JsonEncoder[AntBrood] = DeriveJsonEncoder.gen[AntBrood]

  case class Developing(
      initialTick: Long,
      kind: String = "worker",
      care: Long = 0L,
      laying: Boolean = false,
      development: Option[PopulationBalance.Development] = None
  ) extends AntBrood {
    def small: Boolean = kind == "small" || kind == "emergency-small"
    def profile: PopulationBalance.Development =
      development.getOrElse(PopulationBalance.legacyDevelopment(kind))

    def totalCare: Long = larvaEnd + profile.pupa
    def eggEnd: Long = profile.egg
    def larvaEnd: Long = eggEnd + profile.larva
    def isEgg: Boolean = !laying && care < eggEnd
    def isLarvae: Boolean = !laying && care >= eggEnd && care < larvaEnd
    def isPupae: Boolean = !laying && care >= larvaEnd
    def name: String = (if (kind == "emergency-small") "Emergency small worker"
                        else if (small) "Small worker"
                        else if (kind == "scout") "Scout"
                        else "Worker") +
      (if (laying) " egg being laid"
       else if (isEgg) " egg"
       else if (isLarvae) " larva"
       else " pupa")

  }

  case class Egg(
      initialTick: Long,
  ) extends AntBrood {
    val isEgg: Boolean = true
    val isLarvae: Boolean = false
    val isPupae: Boolean = false
    val name: String = "Egg"
  }

  case class ScoutEgg(initialTick: Long) extends AntBrood {
    val isEgg: Boolean = true
    val isLarvae: Boolean = false
    val isPupae: Boolean = false
    val name: String = "Scout Egg"
  }

  case class Larvae(
      initialTick: Long,
  ) extends AntBrood {
    val isEgg: Boolean = false
    val isLarvae: Boolean = true
    val isPupae: Boolean = false
    val name: String = "Larvae"
  }

  case class Pupae(
      initialTick: Long,
  ) extends AntBrood {
    val isEgg: Boolean = false
    val isLarvae: Boolean = false
    val isPupae: Boolean = true
    val name: String = "Pupae"
  }

  val defaultTicksToGrow: Long = 50

}
