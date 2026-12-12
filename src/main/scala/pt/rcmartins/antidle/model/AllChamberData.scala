package pt.rcmartins.antidle.model

import pt.rcmartins.antidle.model.Chamber._
import zio.json._

case class AllChamberData(
    customLevels: Map[String, Int] = Map.empty,
    nestChamber: NestChamber = NestChamber(0),
    queenChamber: QueenChamber = QueenChamber(0),
    foodStorageChamber: FoodStorageChamber = FoodStorageChamber(0),
    nurseryChamber: NurseryChamber = NurseryChamber(0),
    aphidChamber: AphidChamber = AphidChamber(0),
    repleteChamber: RepleteChamber = RepleteChamber(0),
    wasteChamber: WasteChamber = WasteChamber(0),
    royalNurseryChamber: RoyalNurseryChamber = RoyalNurseryChamber(0),
)

object AllChamberData {

  implicit val decoder: JsonDecoder[AllChamberData] = DeriveJsonDecoder.gen[AllChamberData]
  implicit val encoder: JsonEncoder[AllChamberData] = DeriveJsonEncoder.gen[AllChamberData]

}
