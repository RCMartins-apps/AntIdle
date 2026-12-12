package pt.rcmartins.antidle.model

import pt.rcmartins.antidle.model.Chamber.ChamberType
import zio.json._

sealed trait Chamber {

  def level: Int

  def chamberType: ChamberType

  def name: String = chamberType.name

}

object Chamber {

  sealed trait ChamberType {

    def name: String

  }

  object ChamberType {

    implicit val decoder: JsonDecoder[ChamberType] = DeriveJsonDecoder.gen[ChamberType]
    implicit val encoder: JsonEncoder[ChamberType] = DeriveJsonEncoder.gen[ChamberType]

    final case class Custom(id: String) extends ChamberType {
      override def toString: String = id
      def name: String = pt.rcmartins.antidle.game.balance.ChamberPricing.customTitle(id)
    }

    case object Nest extends ChamberType {
      val name: String = "Expand Nest"
    }

    case object Queen extends ChamberType {
      val name: String = "Queen's Chamber"
    }

    case object FoodStorage extends ChamberType {
      val name: String = "Food Storage Chamber"
    }

    case object Replete extends ChamberType {
      val name: String = "Replete Chamber"
    }

    case object Aphid extends ChamberType {
      val name: String = "Aphid Chamber"
    }

    case object Nursery extends ChamberType {
      val name: String = "Nursery Chamber"
    }

    case object Waste extends ChamberType {
      val name: String = "Waste Chamber"
    }

    case object RoyalNursery extends ChamberType {
      val name: String = "Royal Nursery"
    }

  }

  final case class CustomChamber(chamberType: ChamberType.Custom, level: Int) extends Chamber

  case class NestChamber(
      level: Int,
  ) extends Chamber {
    val chamberType: ChamberType = ChamberType.Nest
  }

  object NestChamber {
    implicit val decoder: JsonDecoder[NestChamber] = DeriveJsonDecoder.gen[NestChamber]
    implicit val encoder: JsonEncoder[NestChamber] = DeriveJsonEncoder.gen[NestChamber]
  }

  case class QueenChamber(
      level: Int,
  ) extends Chamber {
    val chamberType: ChamberType = ChamberType.Queen
  }

  object QueenChamber {
    implicit val decoder: JsonDecoder[QueenChamber] = DeriveJsonDecoder.gen[QueenChamber]
    implicit val encoder: JsonEncoder[QueenChamber] = DeriveJsonEncoder.gen[QueenChamber]
  }

  case class FoodStorageChamber(
      level: Int,
  ) extends Chamber {
    val chamberType: ChamberType = ChamberType.FoodStorage
  }

  object FoodStorageChamber {
    implicit val decoder: JsonDecoder[FoodStorageChamber] =
      DeriveJsonDecoder.gen[FoodStorageChamber]

    implicit val encoder: JsonEncoder[FoodStorageChamber] =
      DeriveJsonEncoder.gen[FoodStorageChamber]

  }

  case class NurseryChamber(
      level: Int,
  ) extends Chamber {
    val chamberType: ChamberType = ChamberType.Nursery
  }

  object NurseryChamber {
    implicit val decoder: JsonDecoder[NurseryChamber] = DeriveJsonDecoder.gen[NurseryChamber]
    implicit val encoder: JsonEncoder[NurseryChamber] = DeriveJsonEncoder.gen[NurseryChamber]
  }

  case class AphidChamber(level: Int) extends Chamber {
    val chamberType: ChamberType = ChamberType.Aphid
  }

  object AphidChamber {
    implicit val decoder: JsonDecoder[AphidChamber] = DeriveJsonDecoder.gen[AphidChamber]
    implicit val encoder: JsonEncoder[AphidChamber] = DeriveJsonEncoder.gen[AphidChamber]
  }

  case class RepleteChamber(level: Int) extends Chamber {
    val chamberType: ChamberType = ChamberType.Replete
  }

  object RepleteChamber {
    implicit val decoder: JsonDecoder[RepleteChamber] = DeriveJsonDecoder.gen[RepleteChamber]
    implicit val encoder: JsonEncoder[RepleteChamber] = DeriveJsonEncoder.gen[RepleteChamber]
  }

  case class WasteChamber(level: Int) extends Chamber {
    val chamberType: ChamberType = ChamberType.Waste
  }

  object WasteChamber {
    implicit val decoder: JsonDecoder[WasteChamber] = DeriveJsonDecoder.gen[WasteChamber]
    implicit val encoder: JsonEncoder[WasteChamber] = DeriveJsonEncoder.gen[WasteChamber]
  }

  case class RoyalNurseryChamber(level: Int) extends Chamber {
    val chamberType: ChamberType = ChamberType.RoyalNursery
  }

  object RoyalNurseryChamber {
    implicit val decoder: JsonDecoder[RoyalNurseryChamber] =
      DeriveJsonDecoder.gen[RoyalNurseryChamber]

    implicit val encoder: JsonEncoder[RoyalNurseryChamber] =
      DeriveJsonEncoder.gen[RoyalNurseryChamber]

  }

}
