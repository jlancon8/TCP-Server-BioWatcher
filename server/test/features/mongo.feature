@mongo
Feature: Serveur TCP branché sur un vrai MongoDB

  Background:
    Given une pile TCP branchée sur un vrai MongoDB

  Scenario: STOREANALYSIS est écrit dans MongoDB
    When le client stocke une analyse unique de valeur "7"
    Then le serveur répond "OK"
    And la mesure est enregistrée en base avec la valeur "7"

  Scenario Outline: la date d'une analyse est convertie de l'heure locale du serveur vers UTC
    Given le serveur est à l'heure de "Europe/Paris"
    When le client stocke une analyse datée du "<date locale>"
    Then le serveur répond "OK"
    And la mesure est enregistrée en base à l'instant "<instant UTC>"

    Examples:
      | date locale         | instant UTC          |
      | 2026-11-04T19:51:27 | 2026-11-04T18:51:27Z |
      | 2026-07-14T10:00:00 | 2026-07-14T08:00:00Z |
