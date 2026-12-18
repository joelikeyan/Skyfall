package skyfall

import java.awt.*
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import javax.swing.SwingUtilities
import org.junit.Test

class RenderTest {
    @Test
    fun drawOfflineAndApprovalStates() {
        SwingUtilities.invokeAndWait {
            val controls = Controls(Options())
            fun layoutTree(c: Container) {
                c.doLayout()
                c.components.filterIsInstance<Container>().forEach(::layoutTree)
            }
            fun draw(name: String) {
                controls.size = controls.preferredSize
                layoutTree(controls)
                val image =
                    BufferedImage(controls.width, controls.height, BufferedImage.TYPE_INT_ARGB)
                val g = image.createGraphics()
                controls.printAll(g)
                g.dispose()
                File("build/previews").mkdirs()
                ImageIO.write(image, "png", File("build/previews/$name.png"))
                check(controls.approve.isVisible == (name == "approval"))
            }
            draw("offline")
            controls.display(
                ViewState(
                    mode = Mode.ACT,
                    connected = true,
                    message = "Send the message to Alex?",
                    confirm = Step("tap", 838, 735),
                )
            )
            draw("approval")
            controls.folded = true
            controls.display(ViewState())
            check(controls.preferredSize == Dimension(58, 58))
            draw("folded")
            val logo = skyfallLogo.resolutionVariants.last() as BufferedImage
            check(logo.width == 512 && logo.height == 512)
            check(logo.getRGB(0, 0) ushr 24 == 0)
            check(logo.getRGB(256, 256) ushr 24 == 255)
            check(skyfallLogo.getResolutionVariant(40.0, 40.0).getWidth(null) == 40)
            check(controls.handle.accessibleContext.accessibleName.contains("Skyfall"))
        }
    }

    @Test
    fun inkAndScaledCaptureUseSameScreenSpace() {
        val view = CanvasInk()
        view.setSize(1920, 1080)
        val image = BufferedImage(view.width, view.height, BufferedImage.TYPE_INT_RGB)
        val before = previewImage(image, "window")
        view.marks = demo
        val g = image.createGraphics()
        view.paint(g)
        g.dispose()
        val after = previewImage(image, "window")
        check(!after.matches(before))
        check(ImageIO.read(after.jpeg.inputStream()).width == 1440)
        check(image.getRGB(365, 410) != Color.BLACK.rgb)
    }
}
