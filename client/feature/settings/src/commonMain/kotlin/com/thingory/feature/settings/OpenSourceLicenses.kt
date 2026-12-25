package com.thingory.feature.settings

/** SPDX 开源协议类型。 */
enum class LicenseSpdx(
    val spdxId: String,
    val fullName: String,
) {
    AGPL_3_0(
        spdxId = "AGPL-3.0",
        fullName = "GNU Affero General Public License v3.0",
    ),
    GPL_3_0(
        spdxId = "GPL-3.0",
        fullName = "GNU General Public License v3.0",
    ),
    APACHE_2_0(
        spdxId = "Apache-2.0",
        fullName = "Apache License 2.0",
    ),
    MIT(
        spdxId = "MIT",
        fullName = "MIT License",
    );

    val licenseText: String
        get() = when (this) {
            AGPL_3_0 -> LicenseTexts.AGPL_3_0
            GPL_3_0 -> LicenseTexts.GPL_3_0
            APACHE_2_0 -> LicenseTexts.APACHE_2_0
            MIT -> LicenseTexts.MIT
        }
}

/** 开源组件展示分组。 */
enum class LicenseCategory(val title: String) {
    PROJECT("本项目"),
    PORTED("移植组件"),
    THIRD_PARTY("第三方依赖"),
}

/** 单个开源组件/项目条目（均严格对应项目真实依赖与声明）。 */
data class OpenSourceLibrary(
    val id: String,
    val name: String,
    val author: String,
    val version: String,
    val license: LicenseSpdx,
    val category: LicenseCategory,
    val url: String,
    val description: String,
    val notice: String? = null,
)

/**
 * 真实依赖与开源许可清单：
 * 严格同步自 `LICENSE`、`prism-ui/NOTICE` 与 `client/gradle/libs.versions.toml`。
 */
object OpenSourceLicenses {
    val all: List<OpenSourceLibrary> = listOf(
        // ---- 本项目 ----
        OpenSourceLibrary(
            id = "thingory",
            name = "Thingory",
            author = "Thingory Contributors",
            version = FALLBACK_APP_VERSION,
            license = LicenseSpdx.AGPL_3_0,
            category = LicenseCategory.PROJECT,
            url = "https://github.com/dingyi222666/thingory",
            description = "个人物品与订阅管理",
            notice = "Copyright (C) 2026 Thingory Contributors. Licensed under GNU AGPL-3.0.",
        ),

        // ---- 移植组件 ----
        OpenSourceLibrary(
            id = "prism-ui",
            name = "Prism UI",
            author = "chen08209",
            version = "0.2.0",
            license = LicenseSpdx.GPL_3_0,
            category = LicenseCategory.PORTED,
            url = "https://github.com/chen08209/prism_ui",
            description = "UI 组件库移植",
            notice = "This module is a Kotlin / Compose Multiplatform port of prism_ui (https://github.com/chen08209/prism_ui, v0.2.0), licensed under GNU GPL v3.0.",
        ),
        OpenSourceLibrary(
            id = "material-color-utilities",
            name = "Material Color Utilities (HCT)",
            author = "Google LLC",
            version = "HCT",
            license = LicenseSpdx.APACHE_2_0,
            category = LicenseCategory.PORTED,
            url = "https://github.com/material-foundation/material-color-utilities",
            description = "HCT 动态取色算法",
            notice = "HCT color math in :prism-ui is derived from Material Color Utilities (Apache-2.0).",
        ),

        // ---- 第三方依赖（源自 gradle/libs.versions.toml） ----
        OpenSourceLibrary(
            id = "kotlin",
            name = "Kotlin",
            author = "JetBrains s.r.o.",
            version = "2.4.20",
            license = LicenseSpdx.APACHE_2_0,
            category = LicenseCategory.THIRD_PARTY,
            url = "https://kotlinlang.org",
            description = "跨平台编程语言",
        ),
        OpenSourceLibrary(
            id = "compose-multiplatform",
            name = "Compose Multiplatform",
            author = "JetBrains s.r.o.",
            version = "1.13.0-alpha01",
            license = LicenseSpdx.APACHE_2_0,
            category = LicenseCategory.THIRD_PARTY,
            url = "https://github.com/JetBrains/compose-multiplatform",
            description = "声明式跨平台 UI 框架",
        ),
        OpenSourceLibrary(
            id = "compose-material-icons",
            name = "Compose Material Icons",
            author = "JetBrains / Google",
            version = "1.7.3",
            license = LicenseSpdx.APACHE_2_0,
            category = LicenseCategory.THIRD_PARTY,
            url = "https://github.com/JetBrains/compose-multiplatform",
            description = "Material 矢量图标集",
        ),
        OpenSourceLibrary(
            id = "kyant-backdrop",
            name = "Backdrop (Liquid Glass)",
            author = "Kyant0",
            version = "2.0.1",
            license = LicenseSpdx.APACHE_2_0,
            category = LicenseCategory.THIRD_PARTY,
            url = "https://github.com/kyant0/backdrop",
            description = "液态玻璃折射渲染",
        ),
        OpenSourceLibrary(
            id = "ktor",
            name = "Ktor Client",
            author = "JetBrains s.r.o.",
            version = "3.6.0",
            license = LicenseSpdx.APACHE_2_0,
            category = LicenseCategory.THIRD_PARTY,
            url = "https://ktor.io",
            description = "跨平台异步 HTTP 客户端",
        ),
        OpenSourceLibrary(
            id = "jetbrains-koog",
            name = "JetBrains Koog",
            author = "JetBrains s.r.o.",
            version = "1.5.0",
            license = LicenseSpdx.APACHE_2_0,
            category = LicenseCategory.THIRD_PARTY,
            url = "https://github.com/JetBrains/koog",
            description = "跨平台 AI Agent 框架（ai.koog:agents-core）",
        ),
        OpenSourceLibrary(
            id = "coil",
            name = "Coil 3",
            author = "Coil Contributors",
            version = "3.6.2",
            license = LicenseSpdx.APACHE_2_0,
            category = LicenseCategory.THIRD_PARTY,
            url = "https://github.com/coil-kt/coil",
            description = "图像加载与缓存",
        ),
        OpenSourceLibrary(
            id = "androidx-room",
            name = "AndroidX Room KMP",
            author = "The Android Open Source Project",
            version = "2.8.5",
            license = LicenseSpdx.APACHE_2_0,
            category = LicenseCategory.THIRD_PARTY,
            url = "https://developer.android.com/jetpack/androidx/releases/room",
            description = "本地 SQLite 数据库",
        ),
        OpenSourceLibrary(
            id = "androidx-sqlite",
            name = "AndroidX SQLite Bundled",
            author = "The Android Open Source Project",
            version = "2.7.1",
            license = LicenseSpdx.APACHE_2_0,
            category = LicenseCategory.THIRD_PARTY,
            url = "https://developer.android.com/jetpack/androidx/releases/sqlite",
            description = "内置跨平台 SQLite 驱动",
        ),
        OpenSourceLibrary(
            id = "androidx-datastore",
            name = "AndroidX DataStore",
            author = "The Android Open Source Project",
            version = "1.3.0-alpha11",
            license = LicenseSpdx.APACHE_2_0,
            category = LicenseCategory.THIRD_PARTY,
            url = "https://developer.android.com/jetpack/androidx/releases/datastore",
            description = "本地键值存储",
        ),
        OpenSourceLibrary(
            id = "androidx-activity-compose",
            name = "AndroidX Activity Compose",
            author = "The Android Open Source Project",
            version = "1.14.0-alpha02",
            license = LicenseSpdx.APACHE_2_0,
            category = LicenseCategory.THIRD_PARTY,
            url = "https://developer.android.com/jetpack/androidx/releases/activity",
            description = "Android Compose 宿主",
        ),
        OpenSourceLibrary(
            id = "jetbrains-lifecycle",
            name = "JetBrains Lifecycle ViewModel",
            author = "JetBrains / AOSP",
            version = "2.11.0",
            license = LicenseSpdx.APACHE_2_0,
            category = LicenseCategory.THIRD_PARTY,
            url = "https://github.com/JetBrains/compose-multiplatform-core",
            description = "跨平台状态管理",
        ),
        OpenSourceLibrary(
            id = "jetbrains-navigation",
            name = "JetBrains Navigation Compose",
            author = "JetBrains / AOSP",
            version = "2.10.0-beta01",
            license = LicenseSpdx.APACHE_2_0,
            category = LicenseCategory.THIRD_PARTY,
            url = "https://github.com/JetBrains/compose-multiplatform-core",
            description = "跨平台导航路由",
        ),
        OpenSourceLibrary(
            id = "koin",
            name = "Koin",
            author = "Kotzilla / Koin Contributors",
            version = "4.2.2",
            license = LicenseSpdx.APACHE_2_0,
            category = LicenseCategory.THIRD_PARTY,
            url = "https://insert-koin.io",
            description = "依赖注入框架",
        ),
        OpenSourceLibrary(
            id = "filekit",
            name = "FileKit",
            author = "Vincent Guillebaud",
            version = "0.16.0",
            license = LicenseSpdx.MIT,
            category = LicenseCategory.THIRD_PARTY,
            url = "https://github.com/vinceglb/FileKit",
            description = "系统文件与图片选择",
        ),
        OpenSourceLibrary(
            id = "kermit",
            name = "Kermit",
            author = "Touchlab",
            version = "2.2.0",
            license = LicenseSpdx.APACHE_2_0,
            category = LicenseCategory.THIRD_PARTY,
            url = "https://github.com/touchlab/Kermit",
            description = "跨平台日志库",
        ),
        OpenSourceLibrary(
            id = "kotlinx-coroutines",
            name = "kotlinx.coroutines",
            author = "JetBrains s.r.o.",
            version = "1.11.0",
            license = LicenseSpdx.APACHE_2_0,
            category = LicenseCategory.THIRD_PARTY,
            url = "https://github.com/Kotlin/kotlinx.coroutines",
            description = "协程与异步流",
        ),
        OpenSourceLibrary(
            id = "kotlinx-serialization",
            name = "kotlinx.serialization",
            author = "JetBrains s.r.o.",
            version = "1.12.0-RC",
            license = LicenseSpdx.APACHE_2_0,
            category = LicenseCategory.THIRD_PARTY,
            url = "https://github.com/Kotlin/kotlinx.serialization",
            description = "JSON 序列化",
        ),
        OpenSourceLibrary(
            id = "kotlinx-datetime",
            name = "kotlinx-datetime",
            author = "JetBrains s.r.o.",
            version = "0.8.0",
            license = LicenseSpdx.APACHE_2_0,
            category = LicenseCategory.THIRD_PARTY,
            url = "https://github.com/Kotlin/kotlinx-datetime",
            description = "日期与时间处理",
        ),
        OpenSourceLibrary(
            id = "kotlinx-io",
            name = "kotlinx-io",
            author = "JetBrains s.r.o.",
            version = "0.9.1",
            license = LicenseSpdx.APACHE_2_0,
            category = LicenseCategory.THIRD_PARTY,
            url = "https://github.com/Kotlin/kotlinx-io",
            description = "跨平台 I/O 原语",
        ),
    )
}

/** 标准开源协议完整正文（AGPL-3.0 / GPL-3.0 / Apache-2.0 / MIT）。 */
object LicenseTexts {
    val MIT: String = """
MIT License

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
    """.trimIndent()

    val APACHE_2_0: String = """
                                 Apache License
                           Version 2.0, January 2004
                        http://www.apache.org/licenses/

TERMS AND CONDITIONS FOR USE, REPRODUCTION, AND DISTRIBUTION

1. Definitions.

"License" shall mean the terms and conditions for use, reproduction,
and distribution as defined by Sections 1 through 9 of this document.

"Licensor" shall mean the copyright owner or entity authorized by
the copyright owner that is granting the License.

"Legal Entity" shall mean the union of the acting entity and all
other entities that control, are controlled by, or are under common
control with that entity. For the purposes of this definition,
"control" means (i) the power, direct or indirect, to cause the
direction or management of such entity, whether by contract or
otherwise, or (ii) ownership of fifty percent (50%) or more of the
outstanding shares, or (iii) beneficial ownership of such entity.

"You" (or "Your") shall mean an individual or Legal Entity
exercising permissions granted by this License.

"Source" form shall mean the preferred form for making modifications,
including but not limited to software source code, documentation
source, and configuration files.

"Object" form shall mean any form resulting from mechanical
transformation or translation of a Source form, including but
not limited to compiled object code, generated documentation,
and conversions to other media types.

"Work" shall mean the work of authorship, whether in Source or
Object form, made available under the License, as indicated by a
copyright notice that is included in or attached to the work.

"Derivative Works" shall mean any work, whether in Source or Object
form, that is based on (or derived from) the Work and for which the
editorial revisions, annotations, elaborations, or other modifications
represent, as a whole, an original work of authorship. For the purposes
of this License, Derivative Works shall not include works that remain
separable from, or merely link (or bind by name) to the interfaces of,
the Work and Derivative Works thereof.

"Contribution" shall mean any work of authorship, including
the original version of the Work and any modifications or additions
to that Work or Derivative Works thereof, that is intentionally
submitted to Licensor for inclusion in the Work by the copyright owner
or by an individual or Legal Entity authorized to submit on behalf of
the copyright owner.

"Contributor" shall mean Licensor and any individual or Legal Entity
on behalf of whom a Contribution has been received by Licensor and
subsequently incorporated within the Work.

2. Grant of Copyright License. Subject to the terms and conditions of
this License, each Contributor hereby grants to You a perpetual,
worldwide, non-exclusive, no-charge, royalty-free, irrevocable
copyright license to reproduce, prepare Derivative Works of,
publicly display, publicly perform, sublicense, and distribute the
Work and such Derivative Works in Source or Object form.

3. Grant of Patent License. Subject to the terms and conditions of
this License, each Contributor hereby grants to You a perpetual,
worldwide, non-exclusive, no-charge, royalty-free, irrevocable
(except as stated in this section) patent license to make, have made,
use, offer to sell, sell, import, and otherwise transfer the Work,
where such license applies only to those patent claims licensable
by such Contributor that are necessarily infringed by their
Contribution(s) alone or by combination of their Contribution(s)
with the Work to which such Contribution(s) was submitted. If You
institute patent litigation against any entity (including a
cross-claim or counterclaim in a lawsuit) alleging that the Work
or a Contribution incorporated within the Work constitutes direct
or contributory patent infringement, then any patent licenses
granted to You under this License for that Work shall terminate
as of the date such litigation is filed.

4. Redistribution. You may reproduce and distribute copies of the
Work or Derivative Works thereof in any medium, with or without
modifications, and in Source or Object form, provided that You
meet the following conditions:

(a) You must give any other recipients of the Work or
    Derivative Works a copy of this License; and

(b) You must cause any modified files to carry prominent notices
    stating that You changed the files; and

(c) You must retain, in the Source form of any Derivative Works
    that You distribute, all copyright, patent, trademark, and
    attribution notices from the Source form of the Work,
    excluding those notices that do not pertain to any part of
    the Derivative Works; and

(d) If the Work includes a "NOTICE" text file as part of its
    distribution, then any Derivative Works that You distribute must
    include a readable copy of the attribution notices contained
    within such NOTICE file, excluding those notices that do not
    pertain to any part of the Derivative Works, in at least one
    of the following places: within a NOTICE text file distributed
    as part of the Derivative Works; within the Source form or
    documentation, if provided along with the Derivative Works; or,
    within a display generated by the Derivative Works, if and
    wherever such third-party notices normally appear.

5. Submission of Contributions. Unless You explicitly state otherwise,
any Contribution intentionally submitted for inclusion in the Work
by You to the Licensor shall be under the terms and conditions of
this License, without any additional terms or conditions.

6. Trademarks. This License does not grant permission to use the trade
names, trademarks, service marks, or product names of the Licensor,
except as required for reasonable and customary use in describing the
origin of the Work and reproducing the content of the NOTICE file.

7. Disclaimer of Warranty. Unless required by applicable law or
agreed to in writing, Licensor provides the Work (and each
Contributor provides its Contributions) on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
implied, including, without limitation, any warranties or conditions
of TITLE, NON-INFRINGEMENT, MERCHANTABILITY, or FITNESS FOR A
PARTICULAR PURPOSE. You are solely responsible for determining the
appropriateness of using or redistributing the Work and assume any
risks associated with Your exercise of permissions under this License.

8. Limitation of Liability. In no event and under no legal theory,
whether in tort (including negligence), contract, or otherwise,
unless required by applicable law (such as deliberate and grossly
negligent acts) or agreed to in writing, shall any Contributor be
liable to You for damages, including any direct, indirect, special,
incidental, or consequential damages of any character arising as a
result of this License or out of the use or inability to use the
Work (including but not limited to damages for loss of goodwill,
work stoppage, computer failure or malfunction, or any and all
other commercial damages or losses), even if such Contributor
has been advised of the possibility of such damages.

9. Accepting Warranty or Additional Liability. While redistributing
the Work or Derivative Works thereof, You may choose to offer,
and charge a fee for, acceptance of support, warranty, indemnity,
or other liability obligations and/or rights consistent with this
License. However, in accepting such obligations, You may act only
on Your own behalf and on Your sole responsibility, not on behalf
of any other Contributor, and only if You agree to indemnify,
defend, and hold each Contributor harmless for any liability
incurred by, or claims asserted against, such Contributor by reason
of your accepting any such warranty or additional liability.

END OF TERMS AND CONDITIONS
    """.trimIndent()

    val GPL_3_0: String = """
                    GNU GENERAL PUBLIC LICENSE
                       Version 3, 29 June 2007

 Copyright (C) 2007 Free Software Foundation, Inc. <https://fsf.org/>
 Everyone is permitted to copy and distribute verbatim copies
 of this license document, but changing it is not allowed.

                            Preamble

  The GNU General Public License is a free, copyleft license for
software and other kinds of works.

  The licenses for most software and other practical works are designed
to take away your freedom to share and change the works. By contrast,
the GNU General Public License is intended to guarantee your freedom to
share and change all versions of a program--to make sure it remains free
software for all its users.

                       TERMS AND CONDITIONS

  0. Definitions.
  "This License" refers to version 3 of the GNU General Public License.
  "The Program" refers to any copyrightable work licensed under this
License. Each licensee is addressed as "you". A "covered work" means
either the unmodified Program or a work based on the Program.
  To "propagate" a work means to do anything with it that, without
permission, would make you directly or secondarily liable for
infringement under applicable copyright law, except executing it on a
computer or modifying a private copy. To "convey" a work means any kind
of propagation that enables other parties to make or receive copies.

  1. Source Code.
  The "source code" for a work means the preferred form of the work
for making modifications to it. "Corresponding Source" for a work in
object code form means all the source code needed to generate, install,
and run the object code and to modify the work, excluding System
Libraries.

  2. Basic Permissions.
  All rights granted under this License are granted for the term of
copyright on the Program, and are irrevocable provided the stated
conditions are met. This License explicitly affirms your unlimited
permission to run the unmodified Program.

  3. Protecting Users' Legal Rights From Anti-Circumvention Law.
  No covered work shall be deemed part of an effective technological
measure under any applicable law fulfilling obligations under article
11 of the WIPO copyright treaty adopted on 20 December 1996.

  4. Conveying Verbatim Copies.
  You may convey verbatim copies of the Program's source code as you
receive it, in any medium, provided that you conspicuously and
appropriately publish on each copy an appropriate copyright notice;
keep intact all notices stating that this License applies to the code;
keep intact all notices of the absence of any warranty; and give all
recipients a copy of this License along with the Program.

  5. Conveying Modified Source Versions.
  You may convey a work based on the Program in the form of source code
under the terms of section 4, provided that you carry prominent notices
of modification and date, license the entire work as a whole under this
License, and preserve Appropriate Legal Notices in interactive UIs.

  6. Conveying Non-Source Forms.
  You may convey a covered work in object code form under the terms of
sections 4 and 5, provided that you also convey the machine-readable
Corresponding Source under the terms of this License (e.g., via a
designated network server at no charge under subsection 6d).

  7. Additional Terms.
  Additional permissions supplement this License by making exceptions
from one or more of its conditions. Non-permissive additional terms
outside section 7(a)-(f) are further restrictions that may be removed.

  8. Termination.
  Any attempt to propagate or modify a covered work except as expressly
provided under this License is void and terminates your rights, subject
to reinstatement upon curing violation within the statutory cure window.

  9. Acceptance Not Required for Having Copies.
  You are not required to accept this License in order to receive or run
a copy of the Program. Modifying or propagating a covered work indicates
acceptance of this License.

  10. Automatic Licensing of Downstream Recipients.
  Each time you convey a covered work, the recipient automatically
receives a license from the original licensors under this License. You
may not impose any further restrictions on the exercise of these rights.

  11. Patents.
  Each contributor grants you a non-exclusive, worldwide, royalty-free
patent license under the contributor's essential patent claims to make,
use, sell, offer for sale, import, and otherwise run, modify, and
propagate the contents of its contributor version.

  12. No Surrender of Others' Freedom.
  If conditions are imposed on you that contradict this License, they do
not excuse you from the conditions of this License.

  13. Use with the GNU Affero General Public License.
  Notwithstanding any other provision of this License, you have
permission to link or combine any covered work with a work licensed
under version 3 of the GNU Affero General Public License into a single
combined work, and to convey the resulting work.

  14. Revised Versions of this License.
  The Free Software Foundation may publish revised and/or new versions
of the GNU General Public License from time to time.

  15. Disclaimer of Warranty.
  THERE IS NO WARRANTY FOR THE PROGRAM, TO THE EXTENT PERMITTED BY
APPLICABLE LAW. EXCEPT WHEN OTHERWISE STATED IN WRITING THE COPYRIGHT
HOLDERS AND/OR OTHER PARTIES PROVIDE THE PROGRAM "AS IS" WITHOUT WARRANTY
OF ANY KIND, EITHER EXPRESSED OR IMPLIED, INCLUDING, BUT NOT LIMITED TO,
THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR
PURPOSE. THE ENTIRE RISK AS TO THE QUALITY AND PERFORMANCE OF THE PROGRAM
IS WITH YOU.

  16. Limitation of Liability.
  IN NO EVENT UNLESS REQUIRED BY APPLICABLE LAW OR AGREED TO IN WRITING
WILL ANY COPYRIGHT HOLDER, OR ANY OTHER PARTY WHO MODIFIES AND/OR CONVEYS
THE PROGRAM AS PERMITTED ABOVE, BE LIABLE TO YOU FOR DAMAGES, INCLUDING ANY
GENERAL, SPECIAL, INCIDENTAL OR CONSEQUENTIAL DAMAGES ARISING OUT OF THE
USE OR INABILITY TO USE THE PROGRAM.

  17. Interpretation of Sections 15 and 16.
  If the disclaimer of warranty and limitation of liability cannot be
given local legal effect, reviewing courts shall apply local law that
most closely approximates an absolute waiver of all civil liability.

Full canonical text: https://www.gnu.org/licenses/gpl-3.0.txt
                     END OF TERMS AND CONDITIONS
    """.trimIndent()

    val AGPL_3_0: String = """
                    GNU AFFERO GENERAL PUBLIC LICENSE
                       Version 3, 19 November 2007

 Copyright (C) 2007 Free Software Foundation, Inc. <https://fsf.org/>
 Everyone is permitted to copy and distribute verbatim copies
 of this license document, but changing it is not allowed.

                            Preamble

  The GNU Affero General Public License is a free, copyleft license for
software and other kinds of works, specifically designed to ensure
cooperation with the community in the case of network server software.

  Developers that use our General Public Licenses protect your rights
with two steps: (1) assert copyright on the software, and (2) offer
you this License which gives you legal permission to copy, distribute
and/or modify the software.

                       TERMS AND CONDITIONS

  0. Definitions.
  "This License" refers to version 3 of the GNU Affero General Public
License. "The Program" refers to any copyrightable work licensed under
this License. A "covered work" means either the unmodified Program or a
work based on the Program. To "convey" a work means any kind of
propagation that enables other parties to make or receive copies. Mere
interaction with a user through a computer network, with no transfer of
a copy, is not conveying.

  1. Source Code.
  The "source code" for a work means the preferred form of the work
for making modifications to it. "Corresponding Source" for a work in
object code form means all the source code needed to generate, install,
and run the object code and to modify the work, excluding System
Libraries.

  2. Basic Permissions.
  All rights granted under this License are granted for the term of
copyright on the Program, and are irrevocable provided the stated
conditions are met. This License explicitly affirms your unlimited
permission to run the unmodified Program.

  3. Protecting Users' Legal Rights From Anti-Circumvention Law.
  No covered work shall be deemed part of an effective technological
measure under any applicable law fulfilling obligations under article
11 of the WIPO copyright treaty adopted on 20 December 1996.

  4. Conveying Verbatim Copies.
  You may convey verbatim copies of the Program's source code as you
receive it, in any medium, provided that you conspicuously and
appropriately publish on each copy an appropriate copyright notice;
keep intact all notices stating that this License applies to the code;
keep intact all notices of the absence of any warranty; and give all
recipients a copy of this License along with the Program.

  5. Conveying Modified Source Versions.
  You may convey a work based on the Program in the form of source code
under the terms of section 4, provided that you carry prominent notices
stating that you modified it and giving a relevant date, license the
entire work as a whole under this License, and display Appropriate Legal
Notices in interactive user interfaces.

  6. Conveying Non-Source Forms.
  You may convey a covered work in object code form under the terms of
sections 4 and 5, provided that you also convey the machine-readable
Corresponding Source under the terms of this License (including network
access at no charge under subsection 6d).

  7. Additional Terms.
  Additional permissions supplement this License by making exceptions
from one or more of its conditions. All other non-permissive additional
terms outside section 7(a)-(f) are further restrictions within the
meaning of section 10.

  8. Termination.
  You may not propagate or modify a covered work except as expressly
provided under this License. Violation terminates your rights, subject
to reinstatement upon curing all violations within the cure period.

  9. Acceptance Not Required for Having Copies.
  You are not required to accept this License in order to receive or run
a copy of the Program. Modifying or propagating a covered work indicates
your acceptance of this License to do so.

  10. Automatic Licensing of Downstream Recipients.
  Each time you convey a covered work, the recipient automatically
receives a license from the original licensors to run, modify, and
propagate that work subject to this License.

  11. Patents.
  Each contributor grants you a non-exclusive, worldwide, royalty-free
patent license under the contributor's essential patent claims to make,
use, sell, offer for sale, import, and otherwise run, modify, and
propagate the contents of its contributor version.

  12. No Surrender of Others' Freedom.
  If conditions are imposed on you that contradict the conditions of
this License, they do not excuse you from the conditions of this License.

  13. Remote Network Interaction; Use with the GNU General Public License.
  Notwithstanding any other provision of this License, if you modify the
Program, your modified version must prominently offer all users
interacting with it remotely through a computer network an opportunity
to receive the Corresponding Source of your version from a network
server at no charge.
  You also have permission to link or combine any covered work with a
work licensed under version 3 of the GNU General Public License into a
single combined work, and to convey the resulting work.

  14. Revised Versions of this License.
  The Free Software Foundation may publish revised and/or new versions
of the GNU Affero General Public License from time to time.

  15. Disclaimer of Warranty.
  THERE IS NO WARRANTY FOR THE PROGRAM, TO THE EXTENT PERMITTED BY
APPLICABLE LAW. EXCEPT WHEN OTHERWISE STATED IN WRITING THE COPYRIGHT
HOLDERS AND/OR OTHER PARTIES PROVIDE THE PROGRAM "AS IS" WITHOUT WARRANTY
OF ANY KIND, EITHER EXPRESSED OR IMPLIED, INCLUDING, BUT NOT LIMITED TO,
THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR
PURPOSE. THE ENTIRE RISK AS TO THE QUALITY AND PERFORMANCE OF THE PROGRAM
IS WITH YOU.

  16. Limitation of Liability.
  IN NO EVENT UNLESS REQUIRED BY APPLICABLE LAW OR AGREED TO IN WRITING
WILL ANY COPYRIGHT HOLDER, OR ANY OTHER PARTY WHO MODIFIES AND/OR CONVEYS
THE PROGRAM AS PERMITTED ABOVE, BE LIABLE TO YOU FOR DAMAGES, INCLUDING ANY
GENERAL, SPECIAL, INCIDENTAL OR CONSEQUENTIAL DAMAGES ARISING OUT OF THE
USE OR INABILITY TO USE THE PROGRAM.

  17. Interpretation of Sections 15 and 16.
  If the disclaimer of warranty and limitation of liability provided
above cannot be given local legal effect according to their terms,
reviewing courts shall apply local law that most closely approximates
an absolute waiver of all civil liability in connection with the Program.

Full canonical text: https://www.gnu.org/licenses/agpl-3.0.txt
                     END OF TERMS AND CONDITIONS
    """.trimIndent()
}
