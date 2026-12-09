<freepi>

tolong perbaiki aplikasinya, kenapa aku tidak bisa inspect jaringan nya padahal sudah ada

<?xml version="1.0" encoding="utf-8"?>
<network-security-config>
    <base-config
        cleartextTrafficPermitted="true">
        <trust-anchors>
            <certificates
                src="user" />
            <certificates
                src="system" />
        </trust-anchors>
    </base-config>
</network-security-config>


tolong di perbaiki agar mempermudah analisis 