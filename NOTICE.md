# 第三方组件声明

本仓库只包含棋弈象棋的应用源码，**不包含**任何第三方引擎二进制或神经网络权重。

## Pikafish

- 上游：https://github.com/official-pikafish/Pikafish
- 参考提交：`d3adf358ce3dc6d68d9caf2cba338a455a4654d7`
- 许可：GNU GPL v3
- 本应用通过独立子进程调用 Pikafish（UCI 协议），未把其源码静态链接进应用。
- 若你自行构建并分发包含 Pikafish 二进制的 APK，需要遵守 GPLv3：随二进制提供许可证与完整对应源码（含你所做的修改）。本仓库不提供该二进制。

## Pikafish NNUE 权重（pikafish.nnue）

- 上游分发位置：https://github.com/official-pikafish/Networks/releases
- 上游 Pikafish 仓库提供 GPLv3 许可文本，并说明训练数据以 ODbL 提供；**该权重文件本身的再分发授权无法在本地确认**。
- 因此本仓库不包含 `pikafish.nnue`，也不对它的再分发作任何授权声明。自行获取和使用的风险由使用者承担。

## 应用自身

应用源码采用 MIT 许可，见 `LICENSE`。第三方组件仍分别适用其自身许可。
