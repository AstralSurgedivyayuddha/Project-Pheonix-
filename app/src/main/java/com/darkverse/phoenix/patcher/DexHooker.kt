package com.darkverse.phoenix.patcher

import org.jf.dexlib2.DexFileFactory
import org.jf.dexlib2.Opcode
import org.jf.dexlib2.Opcodes
import org.jf.dexlib2.builder.MutableMethodImplementation
import org.jf.dexlib2.builder.instruction.BuilderInstruction35c
import org.jf.dexlib2.iface.ClassDef
import org.jf.dexlib2.iface.Method
import org.jf.dexlib2.immutable.ImmutableClassDef
import org.jf.dexlib2.immutable.ImmutableMethod
import org.jf.dexlib2.immutable.reference.ImmutableMethodReference
import org.jf.dexlib2.writer.io.MemoryDataStore
import org.jf.dexlib2.writer.pool.DexPool
import java.io.File

object DexHooker {

    private val TARGET_CLASS_KEYWORDS = listOf(
        "UnityPlayerActivity",
        "MainActivity",
        "GameActivity",
        "SplashActivity",
        "AppActivity"
    )

    fun hookActivityOnCreate(dexBytes: ByteArray, tempDir: File): Pair<ByteArray, Boolean> {
        val tempDex = File(tempDir, "hook_in_${System.nanoTime()}.dex")
        return try {
            tempDex.writeBytes(dexBytes)
            val opcodes = Opcodes.getDefault()
            val dexFile = DexFileFactory.loadDexFile(tempDex, opcodes)

            var hookedCount = 0
            val dexPool = DexPool(opcodes)

            for (classDef in dexFile.classes) {
                val typeName = classDef.type
                // Skip our own loader and AndroidX/Google internal base classes
                val isSafeTarget = !typeName.startsWith("Lcom/darkverse/") &&
                    !typeName.startsWith("Landroidx/") &&
                    !typeName.startsWith("Landroid/") &&
                    !typeName.startsWith("Lcom/google/")

                val isCandidate = isSafeTarget && TARGET_CLASS_KEYWORDS.any {
                    typeName.contains(it, ignoreCase = true)
                }

                if (isCandidate) {
                    val newMethods = mutableListOf<Method>()
                    var classModified = false

                    for (method in classDef.methods) {
                        val isOnCreate = method.name == "onCreate" &&
                            method.parameterTypes.size == 1 &&
                            method.parameterTypes[0] == "Landroid/os/Bundle;" &&
                            method.returnType == "V" &&
                            method.implementation != null

                        if (isOnCreate && !classModified) {
                            val impl = MutableMethodImplementation(method.implementation!!)
                            val registerCount = impl.registerCount
                            val p0Register = (registerCount - method.parameterTypes.size - 1).coerceAtLeast(0)

                            val initRef = ImmutableMethodReference(
                                "Lcom/darkverse/loader/PhoenixLoader;",
                                "init",
                                listOf("Landroid/app/Activity;"),
                                "V"
                            )

                            val insertIndex = if (impl.instructions.size > 1) 1 else 0
                            impl.addInstruction(
                                insertIndex,
                                BuilderInstruction35c(
                                    Opcode.INVOKE_STATIC,
                                    1,
                                    p0Register, 0, 0, 0, 0,
                                    initRef
                                )
                            )

                            newMethods.add(
                                ImmutableMethod(
                                    method.definingClass,
                                    method.name,
                                    method.parameters,
                                    method.returnType,
                                    method.accessFlags,
                                    method.annotations,
                                    method.hiddenApiRestrictions,
                                    impl
                                )
                            )
                            classModified = true
                            hookedCount++
                        } else {
                            newMethods.add(method)
                        }
                    }

                    if (classModified) {
                        val modifiedClass: ClassDef = ImmutableClassDef(
                            classDef.type,
                            classDef.accessFlags,
                            classDef.superclass,
                            classDef.interfaces,
                            classDef.sourceFile,
                            classDef.annotations,
                            classDef.fields,
                            newMethods
                        )
                        dexPool.internClass(modifiedClass)
                    } else {
                        dexPool.internClass(classDef)
                    }
                } else {
                    dexPool.internClass(classDef)
                }
            }

            if (hookedCount == 0) {
                Pair(dexBytes, false)
            } else {
                val dataStore = MemoryDataStore()
                dexPool.writeTo(dataStore)
                Pair(dataStore.data.copyOf(dataStore.size), true)
            }
        } catch (e: Exception) {
            Pair(dexBytes, false)
        } finally {
            runCatching { tempDex.delete() }
        }
    }
}
