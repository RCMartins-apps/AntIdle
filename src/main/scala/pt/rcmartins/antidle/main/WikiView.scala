package pt.rcmartins.antidle.main

import com.raquo.laminar.api.L._
import com.raquo.laminar.nodes.ReactiveHtmlElement
import org.scalajs.dom.HTMLDivElement
import pt.rcmartins.antidle.game.{BroodProgression, Midden, PopulationAging}
import pt.rcmartins.antidle.game.Utils._
import pt.rcmartins.antidle.model.UpgradesData.UpgradeType

private[main] object WikiView {
  def render: ReactiveHtmlElement[HTMLDivElement] = {
    val query = Var("")
    val words = query.signal
      .map(_.trim.toLowerCase(java.util.Locale.ROOT).split("\\s+").filter(_.nonEmpty))
      .distinct

    def matches(title: String, keywords: String, unlocked: Signal[Boolean]): Signal[Boolean] = {
      val terms = title.toLowerCase(java.util.Locale.ROOT) + " " + keywords
      unlocked
        .combineWith(words)
        .map { case (available, tokens) =>
          available && tokens.forall(terms.contains(_))
        }
        .distinct
    }

    val orders = matches("Egg orders", "queue laying", Val(true))
    val care = matches("Larval care", "food feeding brood larvae", Val(true))
    val priority = matches(
      "Brood/Egg priority",
      "care allocation",
      nestSignal.map(BroodProgression.priorityAvailable)
    )
    val routine = matches(
      "Queen’s Routine",
      "automation sugar reserve automatic brood",
      upgradesSignal.map(_(UpgradeType.QueensRoutine).unlocked)
    )
    val emergency = matches(
      "Emergency workers",
      "recovery collapse starvation supplies",
      antsSignal.map(_.standardWorkersUnlocked)
    )
    val aging =
      matches("Aging", "age lifespan deaths expeditions saved time", antsSignal.map(_.ages.active))
    val waste = matches("Waste", "refuse waste carriers feeding", nestSignal.map(Midden.visible))
    val brood = orders
      .combineWith(care, priority, routine, emergency)
      .map { case (a, b, c, d, e) =>
        a || b || c || d || e
      }
      .distinct

    val royal = matches(
      "Royal Brood",
      "daughter queen royal nurses rearing care lineage founding",
      nestSignal.combineWith(antsSignal).map { case (nest, ants) =>
        nest.royalBroodSlots > 0 || ants.royalBrood.nonEmpty || ants.daughterQueens > 0L
      }
    )

    val search = input(
      typ := "text",
      role := "searchbox",
      idAttr := "wiki-search",
      className := "form-control form-control-sm",
      placeholder := "Search topics",
      aria.label := "Search Wiki topics",
      controlled(value <-- query.signal, onInput.mapToValue --> query.writer)
    )

    div(
      className := "settings-wiki",
      div(
        className := "d-flex gap-2 mb-2",
        search,
        child.maybe <-- query.signal
          .map(_.nonEmpty)
          .distinct
          .map(hasQuery =>
            Option.when(hasQuery)(
              button(
                typ := "button",
                className := "btn btn-sm btn-outline-secondary text-nowrap flex-shrink-0",
                "Clear",
                onClick --> { _ =>
                  query.set("")
                  search.ref.focus()
                }
              )
            )
          )
      ),
      child.maybe <-- ifUnlockedOpt(brood)(
        sectionTag(
          h5("Brood"),
          child.maybe <-- ifUnlockedOpt(orders)(
            div(
              h6("Egg orders"),
              p(
                "Egg orders share the queen’s laying queue. Supplies are paid when laying starts. All development stages occupy brood places."
              )
            )
          ),
          child.maybe <-- ifUnlockedOpt(care)(
            div(
              h6("Larval care"),
              p(
                className := "brood-feeding",
                child.text <-- antsSignal.map { ants =>
                  if (ants.standardWorkersUnlocked)
                    "Workers and scouts need food during larval care. Food shortages pause care without losing progress."
                  else "Small workers develop without food during larval care."
                }.distinct
              )
            )
          ),
          child.maybe <-- ifUnlockedOpt(priority)(
            div(
              h6("Brood/Egg priority"),
              p(
                "Workers first and Scouts first give that caste priority for care and the next egg. The queen waits if the preferred order lacks supplies. Balanced lays eggs in order."
              )
            )
          ),
          child.maybe <-- ifUnlockedOpt(routine)(
            div(
              h6("Queen’s Routine"),
              p(
                "The routine keeps your worker target while respecting the sugar reserve. Adults, developing workers, and manual worker orders count toward the target. Scout orders stay manual."
              ),
              p("Aging vacancies are refilled from the idle or default pool.")
            )
          ),
          child.maybe <-- ifUnlockedOpt(emergency)(
            div(
              h6("Emergency workers"),
              p(
                "If the colony runs out of workers, the queen can gather supplies to raise one emergency worker without an open brood place."
              )
            )
          )
        )
      ),
      child.maybe <-- ifUnlockedOpt(royal)(
        sectionTag(
          h5("Royal Brood"),
          p(
            "Up to five Royal Nurses tend one daughter queen. Full staffing takes about 10 minutes. Care pauses when supplies run out and keeps its progress."
          ),
          p("Once the daughter queen matures, open Lineage to review founding the next colony.")
        )
      ),
      child.maybe <-- ifUnlockedOpt(aging)(
        sectionTag(
          h5("Aging"),
          p(
            child.text <-- upgradesSignal.map(upgrades =>
              s"New adults live ${PopulationAging.lifespanText(upgrades)} minutes of simulated time. Aging continues during travel. Overdue ants die on return."
            )
          ),
          p(
            "Stored-time multipliers advance aging with the colony. Deaths are summarized once per minute."
          )
        )
      ),
      child.maybe <-- ifUnlockedOpt(waste)(
        sectionTag(
          h5("Waste"),
          p(
            "Larval feeding creates waste. High waste closes brood places to new eggs. Waste Carriers clear it."
          )
        )
      ),
      p(
        role := "status",
        className := "small text-body-secondary",
        child.text <-- brood
          .combineWith(aging, waste, royal)
          .map { case (showBrood, showAging, showWaste, showRoyal) =>
            if (showBrood || showAging || showWaste || showRoyal) "" else "No matching Wiki topics."
          }
          .distinct
      )
    )
  }

}
