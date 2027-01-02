package pt.rcmartins.antidle.game

import pt.rcmartins.antidle.model.{ActionCost, BasicResources}

/** Sequential forecast at current rates; queued chamber bonuses are not predicted. */
object ConstructionWait {
  sealed trait Blocker
  case object NeedsResources extends Blocker
  case class CapacityTooLow(resource: String) extends Blocker

  def ticks(costs: Seq[ActionCost], resources: BasicResources, rates: ActionCost): Seq[Long] =
    forecast(costs, resources, rates).map(_.getOrElse(-1L))

  def forecast(
      costs: Seq[ActionCost],
      resources: BasicResources,
      rates: ActionCost
  ): Seq[Either[Blocker, Long]] = {
    val initial = Vector(
      resources.sugar,
      resources.protein,
      resources.water,
      resources.resin,
      resources.knowledge,
      resources.tunnelingSpace
    )
    def values(c: ActionCost): Vector[Long] =
      Vector(c.sugar, c.protein, c.water, c.resin, c.knowledge, c.tunnelingSpace)
    val names = Vector("Sugar", "Protein", "Water", "Resin", "Knowledge", "Tunneling space")
    val income = values(rates)
    var stored = initial
    var elapsed: Either[Blocker, Long] = Right(0L)
    costs.map { cost =>
      val required = values(cost)
      elapsed = elapsed.flatMap { previous =>
        val capacity = required.indices.find { i =>
          required(i) > Math.max(stored(i).amount, stored(i).maxAmount)
        }
        capacity match {
          case Some(i) => Left(CapacityTooLow(names(i)))
          case None    =>
            val waits =
              required.indices.map(i => ResourceWait.ticks(required(i), stored(i), income(i)))
            if (waits.exists(_ < 0L)) Left(NeedsResources)
            else {
              val wait = waits.max
              val projected = stored.indices.map { i =>
                val amount = BigInt(stored(i).amount) + BigInt(income(i)) * wait
                // Retained resources above capacity must not disappear in the forecast.
                val ceiling = Math.max(stored(i).amount, stored(i).maxAmount)
                stored(i).copy(amount = amount.max(BigInt(0)).min(BigInt(ceiling)).toLong)
              }.toVector
              if (required.indices.exists(i => projected(i).amount < required(i)))
                Left(NeedsResources)
              else {
                stored = projected.indices
                  .map(i => projected(i).copy(amount = projected(i).amount - required(i)))
                  .toVector
                Right((BigInt(previous) + wait).min(BigInt(Long.MaxValue)).toLong)
              }
            }
        }
      }
      elapsed
    }
  }

}
