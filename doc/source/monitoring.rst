.. _ta_monitoring:

=======================
Monitorování
=======================

Agent hlásí svůj stav a metriky pro skripty nasazení a pro monitorování
v CSC, stejně jako ARON 2. Obojí je na samostatném portu, dostupném jen
z tohoto počítače (127.0.0.1), bez přihlášení:

``http://127.0.0.1:8089/actuator/health/readiness``
  ``UP`` (HTTP 200), když agent nastartoval, odpovídá jeho databáze a
  v pracovním adresáři je volné místo; jinak HTTP 503.

``http://127.0.0.1:8089/actuator/prometheus``
  Metriky ve formátu Prometheus. Které z nich CSC čte, co znamenají a kdy
  upozorní, popisuje soubor :file:`csc-metrics.json` z instalačního balíčku.

Port je ``server.port`` + 1, případně první volný port až do
``server.port`` + 10. Nastavuje ho ``management.server.port``; hodnota ``-1``
monitorování vypne (viz :ref:`ta_ta_config`).

Systémy, které agent zásobuje daty nebo z nich data čte (jádro ARON, Elza,
PEvA II, externí transformátory), do stavu agenta nepatří: jejich výpadek
se projeví jako zaseknutá fronta.


.. _ta_monitoring_queues:

Zaseknuté fronty
================

Každou frontu agenta zpracovává vlastní vlákno. Jeho *stáří posunu* je doba
od chvíle, kdy naposledy dokončilo položku nebo nenašlo nic ke zpracování;
roste tedy jen tehdy, když fronta stojí. CSC upozorní při překročení limitu:

.. list-table::
   :header-rows: 1
   :widths: 30 10 60

   * - Metrika
     - Limit
     - Příčina a co zkontrolovat
   * - ``transfagent.core_queue.progress_age_seconds``
     - 30 min
     - První položka fronty ``core_queue`` opakovaně selhává (položky se
       odesílají popořadě), nebo jádro ARON neodpovídá. V logu je
       „Error in sending data“; položku a její chybu ukáže dotaz
       ``SELECT core_queue_id, apusource_id, error_message FROM core_queue
       ORDER BY core_queue_id LIMIT 1;``
   * - ``transfagent.dao_send.progress_age_seconds``
     - 1 h
     - Odesílání DAO opakovaně selhává („Error in sending dao“,
       „transfer to server failed“), nebo přenos visí.
   * - ``transfagent.transform.progress_age_seconds``
     - 30 min
     - Transformace obrázků se nedokončují: externí transformátory
       (``externaltransformers``) neodpovídají, nebo se opakuje
       „Fail to transform“.
   * - ``transfagent.input.oldest_age_seconds``
     - 6 h
     - Balíček čeká ve složce :file:`input/`: import stojí, je pozastavený
       kvůli plné frontě DAO, nebo balíček nedokáže zpracovat
       („Error in import file“).
   * - ``transfagent.import.failing_age_seconds``
     - 1 h
     - Každý doručený balíček končí ve složce :file:`error/`; důvod je
       v souboru :file:`.err` vedle něj a v logu.
   * - ``transfagent.command.oldest_age_seconds``
     - 1 h
     - Soubor ve složce :file:`input/commands` se nezpracovává: příkaz
       tohoto jména žádný procesor nezná, nebo jeho zpracování opakovaně
       selhává.
   * - ``transfagent.peva.progress_age_seconds``
     - 6 h
     - Synchronizace s PEvA II visí nebo selhává: PEvA II je nedostupná,
       nebo odmítá přihlašovací údaje (viz :ref:`ta_peva`).
   * - ``transfagent.peva.failing_age_seconds``
     - 1 h
     - Synchronizace s PEvA II selhává (stejné příčiny).
   * - ``transfagent.db.last_success_age_seconds``
     - 5 min
     - Databáze neodpovídá, nebo je vyčerpaný fond spojení.
   * - ``disk.free_bytes``
     - 10 GiB
     - Dochází místo v pracovním adresáři (limit platí směrem dolů).
   * - ``jvm.memory.usage_after_gc``
     - 90 %
     - Halda Javy je plná i po úklidu paměti; zvyšte ``-Xmx``.

Ostatní metriky z :file:`csc-metrics.json` (počty položek ve frontách, doba
selhávání jednotlivých front, nejdéle zpracovávaná položka) CSC zobrazuje,
ale neupozorňuje na ně.


Záznamy v logu
==============

Kde fronta stojí, říká i log agenta:

* vlákno, které zpracovává jednu položku déle než 30 minut
  (``monitoring.stuck-threshold-seconds``), se jednou zapíše jako WARN
  „appears STUCK“ i s položkou a zásobníkem vlákna;
* vlákno fronty, které skončilo, se jednou zapíše jako ERROR „has ended
  without a stop request“. Tato fronta se pak nezpracovává až do restartu
  agenta.
