package pt.rcmartins.antidle.game.balance

import zio.json._

case class CatalogLocation(record: String, field: String)
object CatalogLocation {
  implicit val encoder: JsonEncoder[CatalogLocation] = DeriveJsonEncoder.gen[CatalogLocation]
}

case class CatalogProblem(error: String, locations: List[CatalogLocation] = Nil)
object CatalogProblem {
  implicit val encoder: JsonEncoder[CatalogProblem] = DeriveJsonEncoder.gen[CatalogProblem]
}
