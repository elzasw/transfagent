.. _ta_ta:

=======================
Transformační agent
=======================

Komponenta zajišťující transformaci vstupních formátů 
do vnitřní reprezentace publikace. Komponenta bezpečným
způsobem odděluje publikaci a vnitřní informační systémy.
Komponenta má možnost napojení na systémy Elza a PEvA II,
odkud může čerpat data pro publikaci. V průběhu času je
možné přidat konektory na další systémy.

Komponenta poskytuje WSDL rozhraní pro příjem požadavků
od jádra na zaslání daných APU (viz :ref:`api_transform_agent`).

.. toctree::
   :maxdepth: 2
   :numbered: 3
   :caption: Obsah

   install.rst
   config.rst
   input.rst
   peva.rst
   monitoring.rst
   api.rst
