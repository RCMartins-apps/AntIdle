package pt.rcmartins.antidle.game

import pt.rcmartins.antidle.model._

private[game] object SugarProduction {
  final case class Contributions(
      foraging: Long,
      research: Long,
      chambers: Long,
      inherited: Long,
      aphids: Long,
      milestones: Long
  ) {
    def total: Long = foraging + research + chambers + inherited + aphids + milestones
  }

  def contributions(
      ants: AntsData,
      nest: NestAttributes,
      upgrades: UpgradesData,
      availableProtein: Long,
      stats: StatisticsData,
  ): Contributions = {
    val base = Foraging.mixedBasePerTick(ants, upgrades)
    val researched = Foraging.researchedProduction(base, upgrades)
    val afterChambers = ChamberBonuses.production(researched, nest, "sugarCollectors")
    val inherited = Prestige.sugar(afterChambers, ants.lineage)
    val aphids = AphidHusbandry.productionPerTick(ants, nest, upgrades, availableProtein)
    val totalBeforeMilestones = inherited + aphids
    Contributions(
      base,
      researched - base,
      afterChambers - researched,
      inherited - afterChambers,
      aphids,
      ColonyMilestones.sugar(totalBeforeMilestones, stats) - totalBeforeMilestones
    )
  }

}
