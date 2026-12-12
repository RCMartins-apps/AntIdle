package pt.rcmartins.antidle.model

import pt.rcmartins.antidle.game.Constants._
import pt.rcmartins.antidle.game.ChamberBonuses
import pt.rcmartins.antidle.game.balance.ColonyBase
import zio.json._

case class NestAttributes(
    chambers: AllChamberData = AllChamberData(),
    buildQueue: List[BuildTask] = Nil,
//    dirt: Long = 0,
//    deadAnts: Long = 0,
//    detritus: Long = 0,
    maxEggs: Long = QueenChamberBonusMaxEggs,
    maxAnts: Long = InitialColonyPlaces,
    maxBuildQueue: Int = 1,
    dryClearingOutpost: Boolean = false,
    middenBuilt: Boolean = false, // Legacy purchase flag, cleared on decode.
    nurseryRefuse: Long = 0L,
    dryClearingExtensions: Int = 0,
    dryClearingSpecialization: String = "",
    aphidPlacesPerLevel: Int = 10, // Derived from current-colony research on reconciliation.
    aphids: Long = 0L, // Whole animals, not fixed-point worker units.
    aphidSheltersActive: Boolean = false,
    @jsonExclude researchRoyalBroodSlots: Int = 0,
    aphidsInitialized: Boolean = false, // Missing in legacy saves; populate existing chambers once.
) {

  def maxCarcasses: Int =
    (InitialCarcassSlots.toLong + ChamberBonuses.slots(this, "carcass")).min(Int.MaxValue).toInt

  def maxEggsCount: Int = (maxEggs / u).min(Int.MaxValue).toInt
  def maxAntsCount: Int = (maxAnts / u).min(Int.MaxValue).toInt

  def royalBroodSlots: Int =
    (ChamberBonuses.slots(this, "royalBrood").toLong + researchRoyalBroodSlots)
      .min(Int.MaxValue)
      .toInt

}

object NestAttributes {

  implicit val decoder: JsonDecoder[NestAttributes] =
    DeriveJsonDecoder.gen[NestAttributes].map { nest =>
      if (!nest.middenBuilt) nest
      else
        nest.copy(
          middenBuilt = false,
          chambers = nest.chambers.copy(
            wasteChamber = Chamber.WasteChamber(Math.max(1, nest.chambers.wasteChamber.level))
          )
        )
    }

  implicit val encoder: JsonEncoder[NestAttributes] = DeriveJsonEncoder.gen[NestAttributes]

  lazy val initial: NestAttributes = NestAttributes(
    maxEggs = ColonyBase.current.broodPlaces.toLong * u,
    maxAnts = ColonyBase.current.colonyPlaces.toLong * u,
    aphidsInitialized = true
  )

}
