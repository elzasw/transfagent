.. _api_transform_agent:

=====================
Rozhraní pro jádro
=====================

WSDL rozhraní pro transformačního agenta. Nyní obsahuje
jedinou funkci umožňující jeden nebo více datových zdrojů.

Rozhraní volá jádro ARON. Agent ho poskytuje na adrese
``http://<server agenta>:8088/ws/ApuTransformManager``; tuto adresu je
třeba nastavit v konfiguraci portálu (viz :ref:`ta_install`).

Definice rozhraní
=======================

Definice rozhraní WSDL: :download:`aron_transform_agent.wsdl <../../transfagent/src/main/resources/wsdl/aron_transform_agent.wsdl>`

Schéma, které WSDL importuje: :download:`aron_apux.xsd <../../transfagent/src/main/resources/wsdl/aron_apux.xsd>`
