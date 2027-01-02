package pt.rcmartins.antidle.main

import com.raquo.laminar.api.L.{u => _, _}
import com.raquo.laminar.nodes.ReactiveHtmlElement
import org.scalajs.dom.HTMLDivElement
import pt.rcmartins.antidle.game.{ChamberBonuses, RepleteProgression, ResourceIcons}
import pt.rcmartins.antidle.game.UINumbersUtils.prettyNumberStr
import pt.rcmartins.antidle.game.balance.UpgradeBalance
import pt.rcmartins.antidle.game.Utils.snapshotSignal
import pt.rcmartins.antidle.model.UpgradesData.UpgradeType.ProteinStorage

private[main] object ResourceCapacityView {
  def render(resource: String): ReactiveHtmlElement[HTMLDivElement] = {
    val rows = snapshotSignal.map { data =>
      val (limit, bonuses) = resource match {
        case "sugar"   => (data.basicResources.sugar.maxAmount, true)
        case "protein" =>
          (data.basicResources.protein.maxAmount, data.upgrades(ProteinStorage).unlocked)
        case "water"          => (data.basicResources.water.maxAmount, true)
        case "resin"          => (data.basicResources.resin.maxAmount, true)
        case "tunnelingSpace" => (data.basicResources.tunnelingSpace.maxAmount, true)
      }
      val chambers = if (bonuses) {
        ChamberBonuses.storageByChamber(data.nestAttributes, resource).map { case (kind, amount) =>
          kind.name -> amount
        }
      } else Nil
      val repletes = Option.when(resource == "water" && data.ants.repletes > 0L)(
        "Repletes" -> RepleteProgression.storedWaterCapacity(data.ants)
      )
      val research = Option.when(resource == "protein" && bonuses)(
        "Protein Storage research" -> ChamberBonuses.ProteinStorageResearchCapacity
      )
      val customResearch =
        List("Workshop research" -> UpgradeBalance.storageCapacity(resource, data.upgrades))
      var remaining = limit
      val sources = (research.toList ++ customResearch ++ chambers ++ repletes).flatMap {
        case (label, amount) =>
          val share = Math.min(remaining, amount)
          remaining -= share
          Option.when(share > 0L)(label -> share)
      }
      ("Base capacity" -> remaining) :: sources
    }.distinct

    val label = if (resource == "tunnelingSpace") "Tunneling space" else resource.capitalize
    div(
      className := "resource-capacity-details",
      div(
        className := "fw-semibold",
        ResourceIcons.forLabel(label).map(ResourceIcons.icon),
        s"$label capacity"
      ),
      children <-- rows.map(_.map { case (label, amount) =>
        div(
          className := "d-flex justify-content-between gap-2 resource-capacity-source",
          span(label),
          span(className := "text-nowrap", prettyNumberStr(amount))
        )
      })
    )
  }

}
