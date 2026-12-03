package pt.rcmartins.antidle.model

case class ActionBonus(
    sugar: Long = 0L,
    eggs: Long = 0L,
    maxSugar: Long = 0L,
    maxProtein: Long = 0L,
    maxWater: Long = 0L,
    maxRefuse: Long = 0L,
    repleteSlots: Int = 0,
    maxTunnelingSpace: Long = 0L,
    maxEggs: Long = 0L,
    maxAnts: Long = 0L,
    maxCarcasses: Int = 0,
    aphidSlots: Int = 0,
    seedForagerSlots: Int = 0,
    royalBroodSlots: Int = 0,
    broodNurseSlots: Int = 0,
    layingIntervalReduction: Long = 0L,
    maxResin: Long = 0L,
    productionBonuses: List[pt.rcmartins.antidle.game.balance.UpgradeBonus.ProductionPercent] = Nil,
)

object ActionBonus {

  val empty: ActionBonus = ActionBonus()

}
