package pt.rcmartins.antidle.game

import munit.FunSuite
import pt.rcmartins.antidle.game.Constants._
import pt.rcmartins.antidle.model._
import pt.rcmartins.antidle.model.BasicResources.BasicResource

class WastePlaytestSuite extends FunSuite {
  test("compare storage and staffing under repeatable waste loads") {
    val fresh = AllData.initial
    val egg = AntBrood.Developing(0L, "worker")
    val larva = egg.copy(care = egg.eggEnd)
    val workers = 12L * u
    val nursery = fresh.nestAttributes.copy(
      chambers = fresh.nestAttributes.chambers.copy(
        nurseryChamber = Chamber.NurseryChamber(2)
      ),
      nurseryRefuse = 100L * u
    )
    val initial = fresh.copy(
      basicResources = fresh.basicResources.copy(
        sugar = BasicResource(3000L * u, 3000L * u),
        protein = BasicResource(500L * u, 500L * u)
      ),
      nestAttributes = nursery,
      ants = AntsData(workers = workers, eggsAndLarvae = Vector.fill(6)(larva))
    )
    def run(
        label: String,
        sustained: Boolean,
        chamber: Boolean,
        carriers: Int,
        ticks: Int
    ): Unit = {
      val start = initial.copy(
        nestAttributes = nursery.copy(
          chambers =
            nursery.chambers.copy(wasteChamber = Chamber.WasteChamber(if (chamber) 1 else 0))
        ),
        ants = initial.ants.copy(
          tasks = Seq(AntTask.RefuseCarrier -> (carriers.toLong * u)),
          eggsAndLarvae =
            if (sustained) initial.ants.eggsAndLarvae
            else Vector.fill(6)(larva.copy(care = larva.larvaEnd - 20L * u))
        )
      )
      def blocked(data: AllData): Int =
        Midden.blockedBroodPlaces(
          data.nestAttributes,
          BroodProgression.capacity(data.nestAttributes)
        )
      val history = (1 to ticks).scanLeft(start) { (data, _) =>
        val ready =
          if (sustained)
            data.copy(ants = data.ants.copy(eggsAndLarvae = Vector.fill(6)(larva)))
          else data
        val advanced = ready.copy(world = ready.world.copy(currentTick = ready.currentTick + 1L))
        BroodProgression.tick(advanced)
      }
      val states = history.map(blocked)
      val reopen = states.indexWhere(_ < states.head)
      val pressure = states.indexWhere(_ > 0)
      val finalStock = Midden.stored(history.last.nestAttributes)
      println(
        s"WASTE ${label} carriers=$carriers chamber=$chamber reopen=$reopen pressure=$pressure final=$finalStock blockedTicks=${states
            .count(_ > 0)} maxBlocked=${states.max}"
      )
      assert(history.last.basicResources.sugar.amount > 0L)
    }
    run("burst", false, true, 0, 900)
    run("burst", false, false, 1, 900)
    run("sustained", true, true, 0, 900)
    run("sustained", true, false, 1, 900)
    run("full", true, false, 0, 300)
    run("full", true, false, 1, 300)
  }

}
